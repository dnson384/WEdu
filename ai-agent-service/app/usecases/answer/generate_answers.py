from __future__ import annotations

import logging
import math
import threading
import time
from concurrent.futures import CancelledError, ThreadPoolExecutor, as_completed
from dataclasses import dataclass, field

from fastapi import HTTPException

from app.usecases.answer.dto.generate_answers import (
    AIAnswerDTO,
    AIAnswerItemDTO,
    AnswerMissingDTO,
    GenerateAnswersRequest,
    GenerateAnswersResponse,
    GenerateAnswerRequestItem,
)
from app.usecases.answer.services.provider import AnswerBatchTimeout, AnswerLLMProvider
from app.usecases.answer.services.validation import parse_answer_candidate, validate_request_item
from app.usecases.generation.dto.generate_missing_question import AggregatedUsageDTO
from app.usecases.generation.services.llm import LLMUsage

logger = logging.getLogger(__name__)

CHUNK_SIZE = 5
CHUNK_WORKER_OPTIONS = (3, 5, 7, 10)
CALL_TIMEOUT_SECONDS = 120.0
REGENERATION_RESERVE_SECONDS = 60.0
WALL_TIMEOUT_SECONDS = 285.0
MIN_CALL_REMAINING_SECONDS = 45.0
WALL_CLOCK_REASON = "Hết ngân sách wall-clock của batch"
BUDGET_REASON = "Vượt giới hạn số lần gọi LLM cho batch"
INVALID_ANSWER_REASON = "Không thể sinh đủ đáp án hợp lệ sau số vòng lặp cho phép"
DEFAULT_MISSING_REASON = "Chưa có đáp án"


def resolve_chunk_workers(
    chunk_count: int,
    *,
    wall_timeout_seconds: float = WALL_TIMEOUT_SECONDS,
    call_timeout_seconds: float = CALL_TIMEOUT_SECONDS,
    regeneration_reserve_seconds: float = REGENERATION_RESERVE_SECONDS,
    options: tuple[int, ...] = CHUNK_WORKER_OPTIONS,
) -> int:
    wave_budget = call_timeout_seconds + regeneration_reserve_seconds
    for workers in options:
        waves = math.ceil(chunk_count / workers)
        if waves * wave_budget <= wall_timeout_seconds:
            return workers
    return options[-1]


@dataclass
class _ChunkResult:
    usage: LLMUsage = field(default_factory=LLMUsage)
    accepted: dict[str, AIAnswerDTO] = field(default_factory=dict)
    feedback: dict[str, list[str]] = field(default_factory=dict)
    failure_reasons: dict[str, str] = field(default_factory=dict)


@dataclass
class GenerateAnswersUsecase:
    provider: AnswerLLMProvider
    max_regen_rounds: int = 3
    max_total_llm_calls: int | None = None
    chunk_size: int = CHUNK_SIZE
    wall_timeout_seconds: float = WALL_TIMEOUT_SECONDS
    min_call_seconds: float = MIN_CALL_REMAINING_SECONDS
    worker_options: tuple[int, ...] = CHUNK_WORKER_OPTIONS

    def execute(self, request: GenerateAnswersRequest) -> GenerateAnswersResponse:
        ids = [item.id for item in request.requests]
        if len(ids) != len(set(ids)):
            raise HTTPException(status_code=422, detail="id phải là duy nhất trong batch")
        for item in request.requests:
            error = validate_request_item(item)
            if error:
                raise HTTPException(
                    status_code=422, detail={"id": item.id, "message": error}
                )

        chunks = [
            request.requests[index : index + self.chunk_size]
            for index in range(0, len(request.requests), self.chunk_size)
        ]
        call_cap = (
            self.max_total_llm_calls
            if self.max_total_llm_calls is not None
            else len(chunks) * (1 + self.max_regen_rounds)
        )
        workers = resolve_chunk_workers(
            len(chunks),
            wall_timeout_seconds=self.wall_timeout_seconds,
            options=self.worker_options,
        )
        started = time.monotonic()
        calls_used = [0]
        budget_lock = threading.Lock()
        wall_exceeded = threading.Event()

        usage = LLMUsage()
        accepted: dict[str, AIAnswerDTO] = {}
        feedback: dict[str, list[str]] = {item_id: [] for item_id in ids}
        failure_reasons: dict[str, str] = {}
        cancelled_reasons: dict[str, str] = {}

        with ThreadPoolExecutor(max_workers=workers) as executor:
            futures = {
                executor.submit(
                    self._run_chunk,
                    chunk,
                    started,
                    call_cap,
                    calls_used,
                    budget_lock,
                    wall_exceeded,
                ): chunk
                for chunk in chunks
            }
            for future in as_completed(futures):
                chunk = futures[future]
                try:
                    chunk_result = future.result()
                except CancelledError:
                    cancelled_reasons.update(
                        {item.id: WALL_CLOCK_REASON for item in chunk}
                    )
                    continue
                except Exception as exc:
                    reason = f"Lỗi không xác định khi xử lý chunk ({type(exc).__name__})"
                    cancelled_reasons.update({item.id: reason for item in chunk})
                    continue
                usage.merge(chunk_result.usage)
                accepted.update(chunk_result.accepted)
                feedback.update(chunk_result.feedback)
                failure_reasons.update(chunk_result.failure_reasons)
                if wall_exceeded.is_set():
                    for pending_future in futures:
                        if not pending_future.done():
                            pending_future.cancel()

        missing = [
            AnswerMissingDTO(
                id=item_id,
                reason=failure_reasons.get(item_id)
                or cancelled_reasons.get(item_id)
                or (feedback[item_id][0] if feedback.get(item_id) else DEFAULT_MISSING_REASON),
            )
            for item_id in ids
            if item_id not in accepted
        ]
        return GenerateAnswersResponse(
            answers=[
                AIAnswerItemDTO(id=item_id, answer=accepted[item_id])
                for item_id in ids
                if item_id in accepted
            ],
            missing=missing,
            usage=AggregatedUsageDTO(
                model=usage.model,
                promptTokens=usage.prompt_tokens,
                completionTokens=usage.completion_tokens,
                totalTokens=usage.total_tokens,
                cacheHitTokens=usage.cache_hit_tokens,
                llmCalls=usage.calls,
            ),
        )

    def _run_chunk(
        self,
        chunk: list[GenerateAnswerRequestItem],
        batch_started: float,
        call_cap: int,
        calls_used: list[int],
        budget_lock: threading.Lock,
        wall_exceeded: threading.Event,
    ) -> _ChunkResult:
        result = _ChunkResult()
        chunk_started = time.monotonic()
        by_id = {item.id: item for item in chunk}
        pending = list(by_id.keys())
        regen_left = {item_id: self.max_regen_rounds for item_id in pending}
        while pending:
            now = time.monotonic()
            batch_elapsed = now - batch_started
            chunk_elapsed = now - chunk_started
            batch_remaining = self.wall_timeout_seconds - batch_elapsed
            if wall_exceeded.is_set() or batch_remaining < self.min_call_seconds:
                wall_exceeded.set()
                logger.warning(
                    "Dừng sinh đáp án do hết ngân sách wall-clock; "
                    "batch_elapsed=%.1fs, chunk_elapsed=%.1fs, batch_remaining=%.1fs, pending=%d",
                    batch_elapsed,
                    chunk_elapsed,
                    batch_remaining,
                    len(pending),
                )
                result.failure_reasons.update(
                    {item_id: WALL_CLOCK_REASON for item_id in pending}
                )
                break
            with budget_lock:
                if calls_used[0] >= call_cap:
                    result.failure_reasons.update(
                        {item_id: BUDGET_REASON for item_id in pending}
                    )
                    break
                calls_used[0] += 1

            items = [by_id[item_id] for item_id in pending]
            chunk_failure_reasons: dict[str, str] = {}
            try:
                raw_results, chunk_usage = self.provider.generate_chunk(
                    items=items,
                    feedback=result.feedback,
                    failure_reasons=chunk_failure_reasons,
                    remaining_seconds=batch_remaining,
                )
            except AnswerBatchTimeout:
                wall_exceeded.set()
                result.failure_reasons.update(
                    {item_id: WALL_CLOCK_REASON for item_id in pending}
                )
                break
            except Exception as exc:
                reason = f"Lỗi không xác định khi gọi AI ({type(exc).__name__})"
                result.failure_reasons.update({item_id: reason for item_id in pending})
                break
            result.usage.merge(chunk_usage)

            next_pending: list[str] = []
            for item_id in pending:
                raw = raw_results.get(item_id)
                if raw is None:
                    reason = (
                        chunk_failure_reasons.get(item_id)
                        or "AI chưa trả lời đầy đủ hoặc trả JSON không hợp lệ; hãy trả đúng JSON."
                    )
                    result.feedback[item_id] = [
                        reason,
                        "Sửa đáp án đúng cấu trúc và đủ dữ kiện để giải.",
                    ]
                else:
                    answer, reason = parse_answer_candidate(by_id[item_id], raw)
                    if answer is not None:
                        result.accepted[item_id] = answer
                        continue
                    result.feedback[item_id] = [
                        reason or "Đáp án không hợp lệ",
                        "Sửa đáp án đúng cấu trúc và đủ dữ kiện để giải.",
                    ]
                if regen_left[item_id] > 0:
                    regen_left[item_id] -= 1
                    next_pending.append(item_id)
                else:
                    result.failure_reasons[item_id] = (
                        result.feedback[item_id][0] or INVALID_ANSWER_REASON
                    )
            pending = next_pending
        return result
