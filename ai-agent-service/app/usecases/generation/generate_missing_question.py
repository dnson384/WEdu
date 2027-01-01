from __future__ import annotations

import logging
import math
import threading
import time
from concurrent.futures import CancelledError, ThreadPoolExecutor, as_completed
from dataclasses import dataclass
from typing import Any

from fastapi import HTTPException

from app.usecases.generation.dto.generate_missing_question import (
    AIListQuestionsResponse,
    AIQuestionResponse,
    AggregatedUsageDTO,
    GenerateMissingQuestionRequest,
)
from app.usecases.generation.services.llm import LLMProvider, LLMUsage
from app.usecases.generation.services.normalization import canonical_question_key
from app.usecases.generation.services.policy import AgentPolicy
from app.usecases.generation.services.provider import QuestionBatchTimeout
from app.usecases.generation.services.state import ChunkResult, QuestionChunk
from app.usecases.generation.services.validation import question_signature, validate_candidate

logger = logging.getLogger(__name__)

CHUNK_SIZE = 5
CHUNK_WORKER_OPTIONS = (3, 5, 7, 10)
CALL_TIMEOUT_SECONDS = 120.0
WALL_TIMEOUT_SECONDS = 285.0
MIN_CALL_REMAINING_SECONDS = 45.0
WALL_CLOCK_REASON = "Hết ngân sách wall-clock của batch"
BUDGET_REASON = "Vượt giới hạn số lần gọi LLM cho batch"
INVALID_QUESTION_REASON = "Không thể sinh đủ câu hỏi hợp lệ sau số vòng lặp cho phép"
DEFAULT_MISSING_REASON = "Chưa có câu hỏi hợp lệ"
REGEN_FEEDBACK_HINT = (
    "Sinh lại câu hỏi đúng metadata/cấu trúc, không trùng template+variables "
    "và có đủ dữ kiện, đáp án duy nhất."
)


def resolve_chunk_workers(
    chunk_count: int,
    *,
    wall_timeout_seconds: float = WALL_TIMEOUT_SECONDS,
    call_timeout_seconds: float = CALL_TIMEOUT_SECONDS,
    min_call_seconds: float = MIN_CALL_REMAINING_SECONDS,
    options: tuple[int, ...] = CHUNK_WORKER_OPTIONS,
) -> int:
    wave_budget = call_timeout_seconds * 2 + min_call_seconds
    for workers in options:
        waves = math.ceil(chunk_count / workers)
        if waves * wave_budget <= wall_timeout_seconds:
            return workers
    return options[-1]


@dataclass
class GenerateMissingQuestionUsecase:
    provider: LLMProvider
    policy: AgentPolicy
    max_regen_rounds: int = 3
    max_total_llm_calls: int | None = None
    chunk_size: int = CHUNK_SIZE
    wall_timeout_seconds: float = WALL_TIMEOUT_SECONDS
    min_call_seconds: float = MIN_CALL_REMAINING_SECONDS
    worker_options: tuple[int, ...] = CHUNK_WORKER_OPTIONS

    def execute(self, request: GenerateMissingQuestionRequest) -> AIListQuestionsResponse:
        total_questions = sum(item.numberOfQuestions for item in request.requests)
        try:
            self.policy.validate_batch_size(total_questions)
        except ValueError as exc:
            raise HTTPException(status_code=422, detail=str(exc)) from exc

        all_existing_keys: set[tuple[Any, ...]] = set()
        for item in request.requests:
            for existing in item.existingQuestions:
                all_existing_keys.add(
                    canonical_question_key(existing.question, existing.options)
                )

        chunks: list[QuestionChunk] = []
        slot_ids_by_request: list[list[str]] = []
        all_slot_ids: list[str] = []
        for request_index, item in enumerate(request.requests):
            request_slots: list[str] = []
            for slot_index in range(item.numberOfQuestions):
                slot_id = f"r{request_index}-q{slot_index}"
                request_slots.append(slot_id)
                all_slot_ids.append(slot_id)
            slot_ids_by_request.append(request_slots)
            for start in range(0, len(request_slots), self.chunk_size):
                chunks.append(
                    QuestionChunk(
                        item=item,
                        slot_ids=tuple(request_slots[start : start + self.chunk_size]),
                    )
                )

        call_cap = (
            self.max_total_llm_calls
            if self.max_total_llm_calls is not None
            else len(chunks) * 2 * (1 + self.max_regen_rounds)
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
        accepted_keys_lock = threading.Lock()
        global_accepted_keys: set[tuple[Any, ...]] = set()

        usage = LLMUsage()
        accepted: dict[str, AIQuestionResponse] = {}
        feedback: dict[str, list[str]] = {slot_id: [] for slot_id in all_slot_ids}
        failure_reasons: dict[str, str] = {}
        cancelled_reasons: dict[str, str] = {}

        with ThreadPoolExecutor(max_workers=workers) as executor:
            futures = {
                executor.submit(
                    self._run_chunk,
                    chunk,
                    all_existing_keys,
                    global_accepted_keys,
                    accepted_keys_lock,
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
                        {slot_id: WALL_CLOCK_REASON for slot_id in chunk.slot_ids}
                    )
                    continue
                except Exception as exc:
                    reason = f"Lỗi không xác định khi xử lý chunk ({type(exc).__name__})"
                    cancelled_reasons.update(
                        {slot_id: reason for slot_id in chunk.slot_ids}
                    )
                    continue
                usage.merge(chunk_result.usage)
                accepted.update(chunk_result.accepted)
                feedback.update(chunk_result.feedback)
                failure_reasons.update(chunk_result.failure_reasons)
                if wall_exceeded.is_set():
                    for pending_future in futures:
                        if not pending_future.done():
                            pending_future.cancel()

        missing_entries: list[dict[str, Any]] = []
        for request_index, item in enumerate(request.requests):
            missing_slot_ids = [
                slot_id
                for slot_id in slot_ids_by_request[request_index]
                if slot_id not in accepted
            ]
            if not missing_slot_ids:
                continue
            reasons: list[str] = []
            for slot_id in missing_slot_ids:
                reason = (
                    failure_reasons.get(slot_id)
                    or cancelled_reasons.get(slot_id)
                    or (
                        feedback[slot_id][0]
                        if feedback.get(slot_id)
                        else DEFAULT_MISSING_REASON
                    )
                )
                if reason and reason not in reasons:
                    reasons.append(reason)
            missing_entries.append(
                {
                    "chapterId": item.chapterId,
                    "lessonId": item.lessonId,
                    "questionType": item.questionType,
                    "difficultyLevel": item.difficultyLevel,
                    "learningOutcome": item.learningOutcome,
                    "missing": len(missing_slot_ids),
                    "reason": "; ".join(reasons[:3])
                    if reasons
                    else INVALID_QUESTION_REASON,
                }
            )
        if missing_entries:
            raise HTTPException(
                status_code=502,
                detail={
                    "message": INVALID_QUESTION_REASON,
                    "missing": missing_entries,
                },
            )

        questions: list[AIQuestionResponse] = []
        for slot_id in all_slot_ids:
            if slot_id not in accepted:
                raise HTTPException(
                    status_code=502,
                    detail="Số lượng câu hỏi sinh ra không khớp yêu cầu",
                )
            questions.append(accepted[slot_id])

        return AIListQuestionsResponse(
            questions=questions,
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
        chunk: QuestionChunk,
        existing_keys: set[tuple[Any, ...]],
        global_accepted_keys: set[tuple[Any, ...]],
        accepted_keys_lock: threading.Lock,
        batch_started: float,
        call_cap: int,
        calls_used: list[int],
        budget_lock: threading.Lock,
        wall_exceeded: threading.Event,
    ) -> ChunkResult:
        result = ChunkResult()
        chunk_started = time.monotonic()
        pending = list(chunk.slot_ids)
        regen_left = {slot_id: self.max_regen_rounds for slot_id in pending}
        forbidden_payload = [
            {
                "template": q.question.template if q.question else None,
                "variables": (
                    q.question.variables.model_dump()
                    if q.question and q.question.variables
                    else None
                ),
            }
            for q in chunk.item.existingQuestions[:20]
        ]

        while pending:
            now = time.monotonic()
            batch_elapsed = now - batch_started
            chunk_elapsed = now - chunk_started
            batch_remaining = self.wall_timeout_seconds - batch_elapsed
            if wall_exceeded.is_set() or batch_remaining < self.min_call_seconds:
                wall_exceeded.set()
                logger.warning(
                    "Dừng sinh câu hỏi do hết ngân sách wall-clock; "
                    "batch_elapsed=%.1fs, chunk_elapsed=%.1fs, batch_remaining=%.1fs, pending=%d",
                    batch_elapsed,
                    chunk_elapsed,
                    batch_remaining,
                    len(pending),
                )
                result.failure_reasons.update(
                    {slot_id: WALL_CLOCK_REASON for slot_id in pending}
                )
                break
            with budget_lock:
                if calls_used[0] >= call_cap:
                    result.failure_reasons.update(
                        {slot_id: BUDGET_REASON for slot_id in pending}
                    )
                    break
                calls_used[0] += 1

            chunk_failure_reasons: dict[str, str] = {}
            chunk_feedback = {
                slot_id: result.feedback.get(slot_id, []) for slot_id in pending
            }
            try:
                raw_results, generate_usage = self.provider.generate_chunk(
                    item=chunk.item,
                    slot_ids=pending,
                    forbidden_keys=forbidden_payload,
                    feedback=chunk_feedback,
                    failure_reasons=chunk_failure_reasons,
                    remaining_seconds=batch_remaining,
                )
            except QuestionBatchTimeout:
                wall_exceeded.set()
                result.failure_reasons.update(
                    {slot_id: WALL_CLOCK_REASON for slot_id in pending}
                )
                break
            except Exception as exc:
                reason = f"Lỗi không xác định khi gọi AI ({type(exc).__name__})"
                result.failure_reasons.update(
                    {slot_id: reason for slot_id in pending}
                )
                break
            result.usage.merge(generate_usage)

            round_failures: dict[str, str] = {}
            structurally_valid: dict[str, AIQuestionResponse] = {}
            round_keys: set[tuple[Any, ...]] = set()
            with accepted_keys_lock:
                accepted_snapshot = set(global_accepted_keys)
            for slot_id in pending:
                raw = raw_results.get(slot_id)
                if raw is None:
                    round_failures[slot_id] = chunk_failure_reasons.get(
                        slot_id,
                        "AI chưa trả câu hỏi đủ hoặc trả JSON không hợp lệ; hãy trả đúng JSON.",
                    )
                    continue
                failures = validate_candidate(
                    chunk.item,
                    raw,
                    forbidden_keys=existing_keys,
                    accepted_keys=accepted_snapshot,
                )
                if failures:
                    round_failures[slot_id] = (
                        "; ".join(failure.reason for failure in failures[:3])
                        or INVALID_QUESTION_REASON
                    )
                    continue
                key = question_signature(raw)
                if key in round_keys:
                    round_failures[slot_id] = (
                        "duplicate of newly generated question (template+variables)"
                    )
                    continue
                round_keys.add(key)
                structurally_valid[slot_id] = raw

            if structurally_valid:
                now = time.monotonic()
                batch_elapsed = now - batch_started
                batch_remaining = self.wall_timeout_seconds - batch_elapsed
                if wall_exceeded.is_set() or batch_remaining < self.min_call_seconds:
                    wall_exceeded.set()
                    logger.warning(
                        "Dừng sinh câu hỏi trước blind-solve do hết ngân sách wall-clock; "
                        "batch_elapsed=%.1fs, chunk_elapsed=%.1fs, batch_remaining=%.1fs, pending=%d",
                        batch_elapsed,
                        time.monotonic() - chunk_started,
                        batch_remaining,
                        len(pending),
                    )
                    result.failure_reasons.update(
                        {slot_id: WALL_CLOCK_REASON for slot_id in pending}
                    )
                    break
                with budget_lock:
                    if calls_used[0] >= call_cap:
                        result.failure_reasons.update(
                            {slot_id: BUDGET_REASON for slot_id in pending}
                        )
                        break
                    calls_used[0] += 1
                try:
                    solve_results, solve_usage = self.provider.solve_candidates(
                        candidates=structurally_valid,
                        remaining_seconds=batch_remaining,
                    )
                except QuestionBatchTimeout:
                    wall_exceeded.set()
                    result.failure_reasons.update(
                        {slot_id: WALL_CLOCK_REASON for slot_id in pending}
                    )
                    break
                except Exception as exc:
                    reason = (
                        f"Lỗi không xác định khi blind-solve câu hỏi ({type(exc).__name__})"
                    )
                    result.failure_reasons.update(
                        {slot_id: reason for slot_id in pending}
                    )
                    break
                result.usage.merge(solve_usage)

                for slot_id, candidate in structurally_valid.items():
                    solvable, reason = solve_results.get(
                        slot_id, (False, "AI thiếu kết quả blind-solve cho id này")
                    )
                    if solvable:
                        key = question_signature(candidate)
                        with accepted_keys_lock:
                            if key in existing_keys or key in global_accepted_keys:
                                duplicate = True
                            else:
                                global_accepted_keys.add(key)
                                duplicate = False
                        if not duplicate:
                            result.accepted[slot_id] = candidate
                            continue
                        reason = (
                            "duplicate of newly generated question (template+variables)"
                        )
                    round_failures[slot_id] = (
                        reason
                        or "AI không xác nhận được câu hỏi có thể giải được"
                    )

            next_pending: list[str] = []
            for slot_id in pending:
                if slot_id in result.accepted:
                    continue
                reason = round_failures.get(slot_id) or INVALID_QUESTION_REASON
                result.feedback[slot_id] = [reason, REGEN_FEEDBACK_HINT]
                if regen_left[slot_id] > 0:
                    regen_left[slot_id] -= 1
                    next_pending.append(slot_id)
                else:
                    result.failure_reasons[slot_id] = reason
            pending = next_pending
        return result
