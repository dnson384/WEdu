from __future__ import annotations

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
from app.usecases.generation.services.state import RequestState
from app.usecases.generation.services.validation import question_signature, validate_candidate


@dataclass
class GenerateMissingQuestionUsecase:
    provider: LLMProvider
    policy: AgentPolicy

    def execute(self, request: GenerateMissingQuestionRequest) -> AIListQuestionsResponse:
        total_questions = sum(item.numberOfQuestions for item in request.requests)
        try:
            self.policy.validate_batch_size(total_questions)
        except ValueError as exc:
            raise HTTPException(status_code=422, detail=str(exc)) from exc

        usage = LLMUsage()
        states: list[RequestState] = []

        all_existing_keys: set[tuple[Any, ...]] = set()
        for item in request.requests:
            for existing in item.existingQuestions:
                all_existing_keys.add(canonical_question_key(existing.question, existing.options))

        for item in request.requests:
            states.append(RequestState(item=item, forbidden_keys=set(all_existing_keys)))

        global_accepted_keys: set[tuple[Any, ...]] = set()

        for state in states:
            self._generate_for_state(
                state=state,
                count=state.missing_count,
                feedback=[],
                usage=usage,
                global_accepted_keys=global_accepted_keys,
            )

        rounds = 0
        while rounds < self.policy.max_regen_rounds:
            missing_states = [state for state in states if state.missing_count > 0]
            if not missing_states:
                break
            rounds += 1
            for state in missing_states:
                self._generate_for_state(
                    state=state,
                    count=state.missing_count,
                    feedback=self._feedback_for_state(state),
                    usage=usage,
                    global_accepted_keys=global_accepted_keys,
                )

        missing = [
            {
                "chapterId": state.item.chapterId,
                "lessonId": state.item.lessonId,
                "questionType": state.item.questionType,
                "difficultyLevel": state.item.difficultyLevel,
                "learningOutcome": state.item.learningOutcome,
                "missing": state.missing_count,
            }
            for state in states
            if state.missing_count > 0
        ]
        if missing:
            raise HTTPException(
                status_code=502,
                detail={
                    "message": "Không thể sinh đủ câu hỏi hợp lệ sau số vòng lặp cho phép",
                    "missing": missing,
                },
            )

        questions: list[AIQuestionResponse] = []
        for state in states:
            if len(state.accepted) != state.item.numberOfQuestions:
                raise HTTPException(status_code=502, detail="Số lượng câu hỏi sinh ra không khớp yêu cầu")
            questions.extend(state.accepted)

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

    def _feedback_for_state(self, state: RequestState) -> list[str]:
        return [
            "Sinh lại câu hỏi mới, không trùng template+variables với câu đã tồn tại/đã chấp nhận.",
            "Đảm bảo câu có thể giải được, đủ dữ kiện, đáp án duy nhất.",
            f"Cần bổ sung đúng {state.missing_count} câu cho đúng spec.",
        ]

    def _generate_for_state(
        self,
        *,
        state: RequestState,
        count: int,
        feedback: list[str],
        usage: LLMUsage,
        global_accepted_keys: set[tuple[Any, ...]],
    ) -> None:
        if count <= 0:
            return
        if usage.calls >= self.policy.max_total_llm_calls_per_batch:
            raise HTTPException(status_code=502, detail="Vượt giới hạn số lần gọi LLM cho batch")
        try:
            self.policy.assert_llm_budget(usage.calls + 1)
        except RuntimeError as exc:
            raise HTTPException(status_code=502, detail=str(exc)) from exc

        forbidden_payload = [
            {
                "template": q.question.template if q.question else None,
                "variables": q.question.variables.model_dump() if q.question and q.question.variables else None,
            }
            for q in state.item.existingQuestions[:20]
        ]
        # include accepted keys samples in feedback context via forbidden_payload size is limited; validation is authoritative.
        try:
            candidates, gen_usage, model = self.provider.generate_questions(
                item=state.item,
                count=count,
                forbidden_keys=forbidden_payload,
                feedback=feedback,
            )
        except HTTPException:
            raise
        except Exception:
            usage.calls += 1
            raise HTTPException(status_code=502, detail="Lỗi khi gọi LLM sinh câu hỏi")

        usage.add(gen_usage, model)

        for candidate in candidates:
            if state.missing_count <= 0:
                break
            failures = validate_candidate(
                state.item,
                candidate,
                forbidden_keys=state.forbidden_keys,
                accepted_keys=global_accepted_keys,
            )
            if failures:
                continue

            if usage.calls >= self.policy.max_total_llm_calls_per_batch:
                raise HTTPException(status_code=502, detail="Vượt giới hạn số lần gọi LLM cho batch")
            try:
                self.policy.assert_llm_budget(usage.calls + 1)
            except RuntimeError as exc:
                raise HTTPException(status_code=502, detail=str(exc)) from exc
            try:
                solvable, _reason, solve_usage, solve_model = self.provider.solve_question(candidate=candidate)
            except HTTPException:
                raise
            except Exception:
                usage.calls += 1
                continue
            usage.add(solve_usage, solve_model)
            if not solvable:
                continue

            key = question_signature(candidate)
            if key in state.forbidden_keys or key in global_accepted_keys:
                continue
            state.accept(candidate)
            global_accepted_keys.add(key)
