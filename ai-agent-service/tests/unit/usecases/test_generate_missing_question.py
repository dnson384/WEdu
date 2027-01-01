import logging

import pytest
from fastapi import HTTPException

from app.usecases.generation.dto.generate_missing_question import (
    AIListQuestionsResponse,
    ContentDTO,
    GenerateMissingQuestionRequest,
    GenerateMissingQuestionRequestItem,
    QuestionDTO,
    VariablesDTO,
)
from app.usecases.generation.generate_missing_question import (
    BUDGET_REASON,
    WALL_CLOCK_REASON,
    GenerateMissingQuestionUsecase,
    resolve_chunk_workers,
)
from app.usecases.generation.services.llm import LLMUsage
from app.usecases.generation.services.policy import AgentPolicy
from app.usecases.generation.services.provider import QuestionBatchTimeout
from tests.conftest import make_question


def make_item(
    n=1,
    *,
    chapter_id="chapter-1",
    lesson_id="lesson-1",
    question_type="Nhiều lựa chọn",
):
    return GenerateMissingQuestionRequestItem(
        numberOfQuestions=n,
        chapterId=chapter_id,
        chapter="Chương 1",
        lessonId=lesson_id,
        lesson="Bài 1",
        exerciseType="Bài tập",
        questionType=question_type,
        difficultyLevel="Nhận biết",
        learningOutcome="outcome-1",
        existingQuestions=[],
    )


def make_response(item, suffix="1", template=None):
    question = make_question(item, suffix=suffix)
    if template is not None:
        return question.model_copy(
            update={
                "question": ContentDTO(
                    template=template,
                    variables=VariablesDTO(math={"math_0": "x"}, image={}),
                )
            }
        )
    return question


class StubProvider:
    def __init__(
        self,
        *,
        generate=None,
        solve=None,
        solvable=True,
        solve_reason="ok",
        usage_prompt=10,
        usage_completion=5,
    ):
        self.generate = generate
        self.solve = solve
        self.solvable = solvable
        self.solve_reason = solve_reason
        self.usage_prompt = usage_prompt
        self.usage_completion = usage_completion
        self.generate_calls = 0
        self.solve_calls = 0
        self.seen_generate_slots: list[list[str]] = []
        self.seen_feedback: list[dict[str, list[str]]] = []
        self.seen_solve_slots: list[list[str]] = []

    def generate_chunk(
        self,
        *,
        item,
        slot_ids,
        forbidden_keys,
        feedback,
        failure_reasons,
        remaining_seconds,
    ):
        self.generate_calls += 1
        self.seen_generate_slots.append(list(slot_ids))
        self.seen_feedback.append({key: list(value) for key, value in feedback.items()})
        if self.generate is not None:
            results = self.generate(item, slot_ids, feedback, self.generate_calls)
        else:
            results = {
                slot_id: make_question(item, suffix=slot_id) for slot_id in slot_ids
            }
        return results, LLMUsage(
            prompt_tokens=self.usage_prompt,
            completion_tokens=self.usage_completion,
            total_tokens=self.usage_prompt + self.usage_completion,
            model="deepseek-chat",
            calls=1,
        )

    def solve_candidates(self, *, candidates, remaining_seconds):
        self.solve_calls += 1
        self.seen_solve_slots.append(list(candidates.keys()))
        if self.solve is not None:
            results = self.solve(candidates, self.solve_calls)
        else:
            results = {
                slot_id: (self.solvable, self.solve_reason)
                for slot_id in candidates
            }
        return results, LLMUsage(
            prompt_tokens=2,
            completion_tokens=1,
            total_tokens=3,
            model="deepseek-chat",
            calls=1,
        )


def make_usecase(provider, **kwargs):
    return GenerateMissingQuestionUsecase(
        provider=provider, policy=AgentPolicy(), **kwargs
    )


def test_execute_returns_questions_and_aggregated_usage() -> None:
    item = make_item(1)
    provider = StubProvider()

    result = make_usecase(provider).execute(
        GenerateMissingQuestionRequest(requests=[item])
    )

    assert isinstance(result, AIListQuestionsResponse)
    assert len(result.questions) == 1
    assert result.usage is not None
    assert result.usage.llmCalls == 2
    assert result.usage.promptTokens == 12
    assert result.usage.totalTokens == 18


def test_execute_rejects_duplicate_template_and_variables_then_regenerates() -> None:
    item = make_item(1)
    duplicate = make_response(item, "dup", template="Trùng <math_0>")
    item.existingQuestions = [
        QuestionDTO(
            id="q1",
            chapterId=item.chapterId,
            lessonId=item.lessonId,
            exerciseType=item.exerciseType,
            difficultyLevel=item.difficultyLevel,
            learningOutcomes=[item.learningOutcome],
            questionType=item.questionType,
            question=duplicate.question,
            options=duplicate.options,
        )
    ]

    def generate(request_item, slot_ids, feedback, call_number):
        if call_number == 1:
            return {slot_id: duplicate for slot_id in slot_ids}
        return {slot_id: make_response(request_item, slot_id) for slot_id in slot_ids}

    provider = StubProvider(generate=generate)
    result = make_usecase(provider).execute(
        GenerateMissingQuestionRequest(requests=[item])
    )

    assert len(result.questions) == 1
    assert "r0-q0" in result.questions[0].question.template
    assert provider.generate_calls == 2
    assert provider.solve_calls == 1
    assert "duplicate of existing question" in provider.seen_feedback[1]["r0-q0"][0]


def test_execute_fails_fast_when_unsolvable_after_max_rounds() -> None:
    item = make_item(1)
    provider = StubProvider(solvable=False, solve_reason="Câu hỏi thiếu dữ kiện")
    usecase = make_usecase(provider, max_regen_rounds=2)

    with pytest.raises(HTTPException) as exc:
        usecase.execute(GenerateMissingQuestionRequest(requests=[item]))

    assert exc.value.status_code == 502
    assert provider.generate_calls == 3
    assert provider.solve_calls == 3
    missing = exc.value.detail["missing"]
    assert len(missing) == 1
    assert missing[0]["missing"] == 1
    assert "Câu hỏi thiếu dữ kiện" in missing[0]["reason"]


def test_execute_splits_questions_into_chunks_of_five_and_preserves_order() -> None:
    item = make_item(7)
    provider = StubProvider()

    result = make_usecase(provider).execute(
        GenerateMissingQuestionRequest(requests=[item])
    )

    assert len(result.questions) == 7
    assert sorted(len(slots) for slots in provider.seen_generate_slots) == [2, 5]
    assert provider.generate_calls == 2
    assert provider.solve_calls == 2
    assert result.usage is not None
    assert result.usage.llmCalls == 4
    assert [question.question.template for question in result.questions] == [
        f"Câu hỏi r0-q{index} <math_0>" for index in range(7)
    ]


def test_execute_preserves_request_order_across_multiple_requests() -> None:
    first = make_item(2, chapter_id="chapter-a", lesson_id="lesson-a")
    second = make_item(1, chapter_id="chapter-b", lesson_id="lesson-b")
    provider = StubProvider()

    result = make_usecase(provider).execute(
        GenerateMissingQuestionRequest(requests=[first, second])
    )

    assert [question.chapterId for question in result.questions] == [
        "chapter-a",
        "chapter-a",
        "chapter-b",
    ]
    assert [question.question.template for question in result.questions] == [
        "Câu hỏi r0-q0 <math_0>",
        "Câu hỏi r0-q1 <math_0>",
        "Câu hỏi r1-q0 <math_0>",
    ]


def test_execute_regenerates_only_failed_slot_with_feedback() -> None:
    item = make_item(3)

    def generate(request_item, slot_ids, feedback, call_number):
        results = {}
        for slot_id in slot_ids:
            if call_number == 1 and slot_id == "r0-q1":
                results[slot_id] = make_response(
                    request_item, slot_id, template="   "
                )
            else:
                results[slot_id] = make_response(request_item, slot_id)
        return results

    provider = StubProvider(generate=generate)
    result = make_usecase(provider).execute(
        GenerateMissingQuestionRequest(requests=[item])
    )

    assert len(result.questions) == 3
    assert provider.generate_calls == 2
    assert provider.solve_calls == 2
    assert provider.seen_generate_slots == [
        ["r0-q0", "r0-q1", "r0-q2"],
        ["r0-q1"],
    ]
    assert provider.seen_solve_slots[0] == ["r0-q0", "r0-q2"]
    assert "question template must not be blank" in provider.seen_feedback[1]["r0-q1"][0]


def test_execute_keeps_valid_question_when_one_slot_exhausts_regen() -> None:
    item = make_item(3)

    def generate(request_item, slot_ids, feedback, call_number):
        return {
            slot_id: (
                make_response(request_item, slot_id, template="   ")
                if slot_id == "r0-q1"
                else make_response(request_item, slot_id)
            )
            for slot_id in slot_ids
        }

    provider = StubProvider(generate=generate)
    usecase = make_usecase(provider, max_regen_rounds=1)

    with pytest.raises(HTTPException) as exc:
        usecase.execute(GenerateMissingQuestionRequest(requests=[item]))

    assert exc.value.status_code == 502
    assert provider.generate_calls == 2
    assert provider.solve_calls == 1
    missing = exc.value.detail["missing"]
    assert len(missing) == 1
    assert missing[0]["missing"] == 1
    assert "question template must not be blank" in missing[0]["reason"]


def test_execute_reports_last_specific_reason_after_max_regen_rounds() -> None:
    item = make_item(1)

    def solve(candidates, call_number):
        return {
            slot_id: (False, f"blind-solve reason {call_number}")
            for slot_id in candidates
        }

    provider = StubProvider(solve=solve)
    usecase = make_usecase(provider, max_regen_rounds=2)

    with pytest.raises(HTTPException) as exc:
        usecase.execute(GenerateMissingQuestionRequest(requests=[item]))

    assert provider.generate_calls == 3
    assert provider.solve_calls == 3
    assert exc.value.detail["missing"][0]["reason"] == "blind-solve reason 3"


def test_execute_rejects_duplicate_in_same_chunk_and_regenerates() -> None:
    item = make_item(2)

    def generate(request_item, slot_ids, feedback, call_number):
        if call_number == 1:
            duplicate = make_response(request_item, "same")
            return {slot_id: duplicate for slot_id in slot_ids}
        return {slot_id: make_response(request_item, slot_id) for slot_id in slot_ids}

    provider = StubProvider(generate=generate)
    result = make_usecase(provider).execute(
        GenerateMissingQuestionRequest(requests=[item])
    )

    assert len(result.questions) == 2
    assert len({question.question.template for question in result.questions}) == 2
    assert provider.generate_calls == 2
    assert "duplicate of newly generated question" in (
        provider.seen_feedback[1]["r0-q1"][0]
    )


def test_execute_rejects_cross_chunk_duplicate_and_regenerates_unique() -> None:
    first = make_item(1, chapter_id="chapter-a", lesson_id="lesson-a")
    second = make_item(1, chapter_id="chapter-b", lesson_id="lesson-b")

    def generate(request_item, slot_ids, feedback, call_number):
        results = {}
        for slot_id in slot_ids:
            if feedback.get(slot_id):
                results[slot_id] = make_response(
                    request_item,
                    request_item.chapterId,
                    template=f"Câu hỏi {request_item.chapterId} <math_0>",
                )
            else:
                results[slot_id] = make_response(request_item, "dup")
        return results

    provider = StubProvider(generate=generate)
    result = make_usecase(provider).execute(
        GenerateMissingQuestionRequest(requests=[first, second])
    )

    assert len(result.questions) == 2
    assert len({question.question.template for question in result.questions}) == 2
    assert provider.generate_calls >= 3


def test_execute_returns_wall_clock_reason_when_provider_times_out() -> None:
    class TimeoutProvider(StubProvider):
        def generate_chunk(
            self,
            *,
            item,
            slot_ids,
            forbidden_keys,
            feedback,
            failure_reasons,
            remaining_seconds,
        ):
            self.generate_calls += 1
            raise QuestionBatchTimeout("Question batch wall-clock budget exceeded")

    provider = TimeoutProvider()
    usecase = make_usecase(provider)

    with pytest.raises(HTTPException) as exc:
        usecase.execute(GenerateMissingQuestionRequest(requests=[make_item(2)]))

    assert exc.value.status_code == 502
    assert provider.generate_calls == 1
    assert provider.solve_calls == 0
    missing = exc.value.detail["missing"]
    assert len(missing) == 1
    assert missing[0]["missing"] == 2
    assert WALL_CLOCK_REASON in missing[0]["reason"]


def test_execute_does_not_call_provider_when_remaining_below_min_call_seconds() -> None:
    provider = StubProvider()
    usecase = make_usecase(
        provider, wall_timeout_seconds=30, min_call_seconds=45
    )

    with pytest.raises(HTTPException) as exc:
        usecase.execute(GenerateMissingQuestionRequest(requests=[make_item(2)]))

    assert provider.generate_calls == 0
    assert provider.solve_calls == 0
    missing = exc.value.detail["missing"]
    assert missing[0]["missing"] == 2
    assert WALL_CLOCK_REASON in missing[0]["reason"]


def test_execute_logs_batch_and_chunk_elapsed_on_wall_clock_stop(caplog) -> None:
    provider = StubProvider()
    usecase = make_usecase(
        provider, wall_timeout_seconds=30, min_call_seconds=45
    )

    with caplog.at_level(
        logging.WARNING,
        logger="app.usecases.generation.generate_missing_question",
    ):
        with pytest.raises(HTTPException):
            usecase.execute(GenerateMissingQuestionRequest(requests=[make_item()]))

    assert "batch_elapsed=" in caplog.text
    assert "chunk_elapsed=" in caplog.text
    assert "batch_remaining=" in caplog.text
    assert provider.generate_calls == 0


def test_execute_returns_budget_reason_when_explicit_call_cap_exhausted() -> None:
    provider = StubProvider(solvable=False, solve_reason="Câu hỏi thiếu dữ kiện")
    usecase = make_usecase(
        provider, max_regen_rounds=5, max_total_llm_calls=2
    )

    with pytest.raises(HTTPException) as exc:
        usecase.execute(GenerateMissingQuestionRequest(requests=[make_item()]))

    assert provider.generate_calls == 1
    assert provider.solve_calls == 1
    assert exc.value.detail["missing"][0]["reason"] == BUDGET_REASON


def test_execute_uses_dynamic_call_cap_with_regen_rounds() -> None:
    provider = StubProvider(solvable=False, solve_reason="Câu hỏi thiếu dữ kiện")
    usecase = make_usecase(provider, max_regen_rounds=1)

    with pytest.raises(HTTPException) as exc:
        usecase.execute(GenerateMissingQuestionRequest(requests=[make_item()]))

    assert provider.generate_calls == 2
    assert provider.solve_calls == 2
    assert exc.value.detail["missing"][0]["reason"] == "Câu hỏi thiếu dữ kiện"


def test_execute_reports_wall_clock_reason_for_unstarted_chunks() -> None:
    first = make_item(1, chapter_id="chapter-a", lesson_id="lesson-a")
    second = make_item(1, chapter_id="chapter-b", lesson_id="lesson-b")

    class TimeoutProvider(StubProvider):
        def generate_chunk(
            self,
            *,
            item,
            slot_ids,
            forbidden_keys,
            feedback,
            failure_reasons,
            remaining_seconds,
        ):
            self.generate_calls += 1
            raise QuestionBatchTimeout("Question batch wall-clock budget exceeded")

    provider = TimeoutProvider()
    usecase = make_usecase(provider, worker_options=(1,))

    with pytest.raises(HTTPException) as exc:
        usecase.execute(GenerateMissingQuestionRequest(requests=[first, second]))

    missing = exc.value.detail["missing"]
    assert len(missing) == 2
    assert all(WALL_CLOCK_REASON in entry["reason"] for entry in missing)


def test_resolve_chunk_workers_reserves_regeneration_headroom() -> None:
    assert resolve_chunk_workers(1) == 3
    assert resolve_chunk_workers(3) == 3
    assert resolve_chunk_workers(5) == 5
    assert resolve_chunk_workers(6) == 7
    assert resolve_chunk_workers(7) == 7
    assert resolve_chunk_workers(8) == 10
    assert resolve_chunk_workers(14) == 10


def test_settings_question_defaults_and_env_overrides(monkeypatch) -> None:
    from app.config.settings import (
        AI_AGENT_QUESTION_BATCH_TIMEOUT_SECONDS_ENV,
        AI_AGENT_QUESTION_MAX_REGEN_ROUNDS_ENV,
        AI_AGENT_QUESTION_MAX_TOTAL_LLM_CALLS_ENV,
        AI_AGENT_QUESTION_MIN_CALL_SECONDS_ENV,
        AI_AGENT_QUESTION_TIMEOUT_SECONDS_ENV,
        Settings,
    )

    defaults = Settings(
        internal_api_key="internal",
        deepseek_api_key="deepseek",
        deepseek_base_url="https://example.test",
        deepseek_model="deepseek-chat",
        timeout_seconds=30.0,
        max_regen_rounds=2,
        max_total_llm_calls_per_batch=30,
    )
    assert defaults.question_timeout_seconds == 120.0
    assert defaults.question_batch_timeout_seconds == 285.0
    assert defaults.question_min_call_seconds == 45.0
    assert defaults.question_max_regen_rounds == 3
    assert defaults.question_max_total_llm_calls is None
    assert defaults.timeout_seconds == 30.0
    assert defaults.max_regen_rounds == 2
    assert defaults.max_total_llm_calls_per_batch == 30

    monkeypatch.setenv("AI_AGENT_INTERNAL_API_KEY", "internal")
    monkeypatch.setenv("DEEPSEEK_API_KEY", "deepseek")
    for env_name in (
        AI_AGENT_QUESTION_TIMEOUT_SECONDS_ENV,
        AI_AGENT_QUESTION_BATCH_TIMEOUT_SECONDS_ENV,
        AI_AGENT_QUESTION_MIN_CALL_SECONDS_ENV,
        AI_AGENT_QUESTION_MAX_REGEN_ROUNDS_ENV,
        AI_AGENT_QUESTION_MAX_TOTAL_LLM_CALLS_ENV,
    ):
        monkeypatch.delenv(env_name, raising=False)
    from_env = Settings.from_env()
    assert from_env.question_timeout_seconds == 120.0
    assert from_env.question_batch_timeout_seconds == 285.0
    assert from_env.question_min_call_seconds == 45.0
    assert from_env.question_max_regen_rounds == 3
    assert from_env.question_max_total_llm_calls is None

    monkeypatch.setenv(AI_AGENT_QUESTION_TIMEOUT_SECONDS_ENV, "90")
    monkeypatch.setenv(AI_AGENT_QUESTION_BATCH_TIMEOUT_SECONDS_ENV, "250")
    monkeypatch.setenv(AI_AGENT_QUESTION_MIN_CALL_SECONDS_ENV, "40")
    monkeypatch.setenv(AI_AGENT_QUESTION_MAX_REGEN_ROUNDS_ENV, "4")
    monkeypatch.setenv(AI_AGENT_QUESTION_MAX_TOTAL_LLM_CALLS_ENV, "80")
    overridden = Settings.from_env()
    assert overridden.question_timeout_seconds == 90.0
    assert overridden.question_batch_timeout_seconds == 250.0
    assert overridden.question_min_call_seconds == 40.0
    assert overridden.question_max_regen_rounds == 4
    assert overridden.question_max_total_llm_calls == 80
