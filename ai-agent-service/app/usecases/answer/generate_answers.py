from __future__ import annotations

from dataclasses import dataclass

from fastapi import HTTPException

from app.usecases.answer.dto.generate_answers import (
    AIAnswerDTO,
    AIAnswerItemDTO,
    GenerateAnswersRequest,
    GenerateAnswersResponse,
)
from app.usecases.answer.services.provider import AnswerBatchTimeout, AnswerLLMProvider
from app.usecases.answer.services.validation import parse_answer_candidate, validate_request_item
from app.usecases.generation.dto.generate_missing_question import AggregatedUsageDTO
from app.usecases.generation.services.llm import LLMUsage


@dataclass
class GenerateAnswersUsecase:
    provider: AnswerLLMProvider
    max_regen_rounds: int = 2
    max_total_llm_calls: int | None = None

    def execute(self, request: GenerateAnswersRequest) -> GenerateAnswersResponse:
        ids = [item.id for item in request.requests]
        call_cap = (
            self.max_total_llm_calls
            if self.max_total_llm_calls is not None
            else len(ids) * (1 + self.max_regen_rounds)
        )
        if len(ids) != len(set(ids)):
            raise HTTPException(status_code=422, detail="id phải là duy nhất trong batch")
        by_id = {item.id: item for item in request.requests}
        for item in request.requests:
            error = validate_request_item(item)
            if error:
                raise HTTPException(
                    status_code=422, detail={"id": item.id, "message": error}
                )

        usage = LLMUsage()
        accepted: dict[str, AIAnswerDTO] = {}
        feedback: dict[str, list[str]] = {item_id: [] for item_id in ids}
        failure_reasons: dict[str, str] = {}
        pending = list(ids)
        rounds = 0
        while pending:
            if usage.calls + len(pending) > call_cap:
                raise self._failure(
                    "Vượt giới hạn số lần gọi LLM cho batch", pending, feedback
                )
            items = [by_id[item_id] for item_id in pending]
            failure_reasons.clear()
            try:
                raw_results, batch_usage = self.provider.generate_answers(
                    items=items, feedback=feedback, failure_reasons=failure_reasons
                )
            except AnswerBatchTimeout as exc:
                raise self._failure(str(exc), pending, feedback) from exc
            usage.merge(batch_usage)

            next_pending: list[str] = []
            for item_id in pending:
                raw = raw_results.get(item_id)
                if raw is None:
                    reason = failure_reasons.get(item_id)
                    feedback[item_id] = [
                        reason
                        or "AI chưa trả lời đầy đủ hoặc trả JSON không hợp lệ; hãy trả đúng JSON.",
                        "Sửa đáp án đúng cấu trúc và đủ dữ kiện để giải.",
                    ]
                    next_pending.append(item_id)
                    continue
                answer, reason = parse_answer_candidate(by_id[item_id], raw)
                if answer is None:
                    feedback[item_id] = [
                        reason or "Đáp án không hợp lệ",
                        "Sửa đáp án đúng cấu trúc và đủ dữ kiện để giải.",
                    ]
                    next_pending.append(item_id)
                else:
                    accepted[item_id] = answer
            pending = next_pending
            if not pending:
                break
            if rounds >= self.max_regen_rounds:
                break
            rounds += 1

        if pending or len(accepted) != len(ids):
            raise self._failure(
                "Không thể sinh đủ đáp án hợp lệ sau số vòng lặp cho phép",
                pending,
                feedback,
            )

        return GenerateAnswersResponse(
            answers=[AIAnswerItemDTO(id=item_id, answer=accepted[item_id]) for item_id in ids],
            usage=AggregatedUsageDTO(
                model=usage.model,
                promptTokens=usage.prompt_tokens,
                completionTokens=usage.completion_tokens,
                totalTokens=usage.total_tokens,
                cacheHitTokens=usage.cache_hit_tokens,
                llmCalls=usage.calls,
            ),
        )

    def _failure(
        self,
        message: str,
        pending: list[str],
        feedback: dict[str, list[str]],
    ) -> HTTPException:
        return HTTPException(
            status_code=502,
            detail={
                "message": message,
                "missing": [
                    {
                        "id": item_id,
                        "reason": feedback[item_id][0] if feedback[item_id] else "Chưa có đáp án",
                    }
                    for item_id in pending
                ],
            },
        )
