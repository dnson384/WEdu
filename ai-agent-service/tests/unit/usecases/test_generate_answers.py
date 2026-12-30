import json
import logging

import httpx
import pytest
from fastapi import HTTPException
from pydantic import ValidationError

from app.usecases.answer.dto.generate_answers import GenerateAnswersRequest
from app.usecases.answer.generate_answers import (
    BUDGET_REASON,
    WALL_CLOCK_REASON,
    GenerateAnswersUsecase,
    resolve_chunk_workers,
)
from app.usecases.answer.services.provider import AnswerBatchTimeout, AnswerDeepSeekProvider
from tests.conftest import FakeAnswerProvider, make_answer_item, make_valid_answer


def make_request(items=None):
    return GenerateAnswersRequest.model_validate(
        {"requests": items if items is not None else [make_answer_item()]}
    )


def test_execute_returns_answers_in_request_order_and_aggregated_usage() -> None:
    items = [
        make_answer_item("q1", "Nhiều lựa chọn"),
        make_answer_item("q2", "Đúng sai"),
        make_answer_item("q3", "Trả lời ngắn"),
    ]
    responses = {item["id"]: make_valid_answer(item["type"]) for item in items}
    provider = FakeAnswerProvider(responses)
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(GenerateAnswersRequest.model_validate({"requests": items}))

    assert [a.id for a in result.answers] == ["q1", "q2", "q3"]
    assert result.missing == []
    assert result.answers[0].answer.choice == 1
    assert result.answers[1].answer.statements == [True, False, True, False]
    assert result.answers[2].answer.numericValue == 9.8
    assert provider.calls == 1
    assert result.usage is not None
    assert result.usage.llmCalls == 1
    assert result.usage.totalTokens == 30
    assert result.usage.model == "test-model"


def test_execute_accepts_all_valid_answers_from_real_provider_chunk_responses() -> None:
    items = [make_answer_item(f"q{index}") for index in range(1, 8)]
    expected = {item["id"]: make_valid_answer("Nhiều lựa chọn") for item in items}
    requested_chunks: list[list[str]] = []

    def handler(request: httpx.Request) -> httpx.Response:
        body = json.loads(request.content)
        question_list = json.loads(
            body["messages"][0]["content"][1]["text"].removeprefix(
                "DANH SÁCH CÂU HỎI:\n"
            )
        )
        chunk_ids = [entry["id"] for entry in question_list]
        requested_chunks.append(chunk_ids)
        content = json.dumps(
            {
                "answers": [
                    {"id": item_id, "answer": expected[item_id]}
                    for item_id in chunk_ids
                ]
            },
            ensure_ascii=False,
        )
        return httpx.Response(
            200,
            json={
                "model": "deepseek-flash",
                "choices": [
                    {
                        "finish_reason": "stop",
                        "message": {"content": content},
                    }
                ],
                "usage": {
                    "prompt_tokens": 10,
                    "completion_tokens": 20,
                    "total_tokens": 30,
                    "prompt_cache_hit_tokens": 0,
                },
            },
        )

    provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="key",
        model="deepseek-flash",
        transport=httpx.MockTransport(handler),
    )
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(make_request(items))

    assert sorted(len(chunk) for chunk in requested_chunks) == [2, 5]
    assert {item_id for chunk in requested_chunks for item_id in chunk} == {
        item["id"] for item in items
    }
    assert [entry.id for entry in result.answers] == [item["id"] for item in items]
    assert result.missing == []
    assert result.usage is not None
    assert result.usage.llmCalls == 2


def test_execute_regenerates_only_invalid_items_with_feedback() -> None:
    bad = make_valid_answer("Nhiều lựa chọn")
    bad["choice"] = 99
    responses = {
        "q1": bad,
        "q2": make_valid_answer("Nhiều lựa chọn"),
    }

    def responder(items, feedback, call_number):
        if call_number == 1:
            return {item.id: responses.get(item.id) for item in items}
        return {item.id: make_valid_answer("Nhiều lựa chọn") for item in items}

    provider = FakeAnswerProvider(responder)
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(
        make_request([make_answer_item("q1"), make_answer_item("q2")])
    )

    assert provider.calls == 2
    assert [a.id for a in result.answers] == ["q1", "q2"]
    assert result.missing == []
    assert provider.seen_feedback[1]["q1"]
    assert "q2" not in provider.seen_feedback[1]
    assert result.usage is not None
    assert result.usage.llmCalls == 2
    assert result.usage.totalTokens == 60


def test_execute_returns_missing_reason_after_regen_rounds() -> None:
    provider = FakeAnswerProvider({"q1": {"unanswerable": True}})
    usecase = GenerateAnswersUsecase(provider=provider, max_regen_rounds=2)

    result = usecase.execute(make_request())

    assert result.answers == []
    assert [entry.id for entry in result.missing] == ["q1"]
    assert result.missing[0].reason == (
        "AI không đủ dữ kiện để giải; cần moderator nhập đáp án"
    )
    assert provider.calls == 3


def test_execute_allows_three_regen_rounds_per_question() -> None:
    def responder(items, feedback, call_number):
        if call_number <= 3:
            return {"q1": None}
        return {"q1": make_valid_answer("Nhiều lựa chọn")}

    provider = FakeAnswerProvider(responder)
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(make_request([make_answer_item("q1")]))

    assert provider.calls == 4
    assert [entry.id for entry in result.answers] == ["q1"]
    assert result.missing == []


def test_execute_reports_last_specific_reason_after_three_regen_rounds() -> None:
    provider = FakeAnswerProvider({"q1": {"unanswerable": True}})
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(make_request([make_answer_item("q1")]))

    assert provider.calls == 4
    assert result.answers == []
    assert [entry.reason for entry in result.missing] == [
        "AI không đủ dữ kiện để giải; cần moderator nhập đáp án"
    ]


def test_execute_keeps_valid_answers_when_one_question_exhausts_regen_rounds() -> None:
    items = [make_answer_item(f"q{index}") for index in range(1, 6)]

    def responder(batch_items, feedback, call_number):
        return {
            item.id: (
                {"unanswerable": True}
                if item.id == "q3"
                else make_valid_answer("Nhiều lựa chọn")
            )
            for item in batch_items
        }

    provider = FakeAnswerProvider(responder)
    usecase = GenerateAnswersUsecase(provider=provider, max_regen_rounds=3)

    result = usecase.execute(make_request(items))

    assert provider.calls == 4
    assert [entry.id for entry in result.answers] == ["q1", "q2", "q4", "q5"]
    assert [entry.id for entry in result.missing] == ["q3"]


def test_execute_returns_missing_wall_clock_when_batch_timeout() -> None:
    class TimeoutProvider(FakeAnswerProvider):
        def generate_chunk(self, *, items, feedback, failure_reasons, remaining_seconds):
            raise AnswerBatchTimeout("Answer batch wall-clock budget exceeded")

    provider = TimeoutProvider()
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(make_request())

    assert result.answers == []
    assert [(entry.id, entry.reason) for entry in result.missing] == [
        ("q1", WALL_CLOCK_REASON)
    ]


def test_execute_does_not_call_provider_when_remaining_below_min_call_seconds() -> None:
    provider = FakeAnswerProvider({})
    usecase = GenerateAnswersUsecase(
        provider=provider, wall_timeout_seconds=30, min_call_seconds=45
    )

    result = usecase.execute(make_request([make_answer_item("q1"), make_answer_item("q2")]))

    assert provider.calls == 0
    assert result.answers == []
    assert [entry.reason for entry in result.missing] == [
        WALL_CLOCK_REASON,
        WALL_CLOCK_REASON,
    ]


def test_execute_logs_batch_and_chunk_elapsed_on_wall_clock_stop(caplog) -> None:
    provider = FakeAnswerProvider({})
    usecase = GenerateAnswersUsecase(
        provider=provider, wall_timeout_seconds=30, min_call_seconds=45
    )

    with caplog.at_level(logging.WARNING, logger="app.usecases.answer.generate_answers"):
        result = usecase.execute(make_request())

    assert result.answers == []
    assert "batch_elapsed=" in caplog.text
    assert "chunk_elapsed=" in caplog.text
    assert "batch_remaining=" in caplog.text
    assert provider.calls == 0


def test_execute_returns_missing_when_llm_call_budget_exceeded() -> None:
    provider = FakeAnswerProvider({})
    usecase = GenerateAnswersUsecase(
        provider=provider, max_regen_rounds=5, max_total_llm_calls=2
    )

    result = usecase.execute(make_request())

    assert result.answers == []
    assert result.missing[0].reason == BUDGET_REASON
    assert provider.calls == 2


def test_execute_rejects_duplicate_ids_with_422() -> None:
    provider = FakeAnswerProvider({})
    usecase = GenerateAnswersUsecase(provider=provider)

    with pytest.raises(HTTPException) as exc:
        usecase.execute(make_request([make_answer_item("q1"), make_answer_item("q1")]))

    assert exc.value.status_code == 422
    assert provider.calls == 0


def test_execute_rejects_image_key_outside_snapshot_with_422() -> None:
    item = make_answer_item("q1", image_key="media/a.png")
    item["imageDataUrls"] = {"media/foreign.png": "data:image/png;base64,aGVsbG8="}
    provider = FakeAnswerProvider({})
    usecase = GenerateAnswersUsecase(provider=provider)

    with pytest.raises(HTTPException) as exc:
        usecase.execute(make_request([item]))

    assert exc.value.status_code == 422
    assert provider.calls == 0


def test_execute_rejects_invalid_data_url_at_schema_validation() -> None:
    item = make_answer_item("q1", image_key="media/a.png")
    item["imageDataUrls"] = {"media/a.png": "https://example.test/a.png"}

    with pytest.raises(ValidationError):
        make_request([item])


def test_execute_regenerates_when_answer_reuses_foreign_image_key() -> None:
    item = make_answer_item("q1", image_key="media/a.png")
    bad = make_valid_answer("Nhiều lựa chọn")
    bad["content"] = {
        "template": "Chọn <math_0> <img_0>",
        "variables": {"math": {"math_0": "F=ma"}, "image": {"img_0": "media/foreign.png"}},
    }

    def responder(items, feedback, call_number):
        if call_number == 1:
            return {"q1": bad}
        good = make_valid_answer("Nhiều lựa chọn")
        good["content"] = {
            "template": "Chọn <math_0> <img_0>",
            "variables": {"math": {"math_0": "F=ma"}, "image": {"img_0": "media/a.png"}},
        }
        return {"q1": good}

    provider = FakeAnswerProvider(responder)
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(make_request([item]))

    assert provider.calls == 2
    assert result.missing == []
    assert result.answers[0].answer.content.variables.image == {"img_0": "media/a.png"}


def test_execute_returns_missing_when_malformed_content_placeholder() -> None:
    item = make_answer_item("q1", "Trả lời ngắn")
    bad = make_valid_answer("Trả lời ngắn")
    bad["content"] = {
        "template": "Tính <math_bad>",
        "variables": {"math": {}, "image": {}},
    }
    provider = FakeAnswerProvider({"q1": bad})
    usecase = GenerateAnswersUsecase(provider=provider, max_regen_rounds=0)

    result = usecase.execute(make_request([item]))

    assert result.answers == []
    assert len(result.missing) == 1
    assert result.missing[0].reason == "content has malformed placeholder"


def test_execute_returns_missing_when_short_answer_has_no_accepted_or_numeric() -> None:
    item = make_answer_item("q1", "Trả lời ngắn")
    bad = {
        "accepted": None,
        "content": {
            "template": "Tính <math_0>",
            "variables": {"math": {"math_0": "x"}, "image": {}},
        },
    }
    provider = FakeAnswerProvider({"q1": bad})
    usecase = GenerateAnswersUsecase(provider=provider, max_regen_rounds=0)

    result = usecase.execute(make_request([item]))

    assert result.answers == []
    assert len(result.missing) == 1


def test_execute_splits_28_items_into_six_chunks_of_five_and_regenerates_failed_ids() -> None:
    items = [make_answer_item(f"q{index}") for index in range(1, 29)]

    def responder(batch_items, feedback, call_number):
        return {
            item.id: (
                None
                if not feedback.get(item.id) and item.id in ("q1", "q28")
                else make_valid_answer(item.type)
            )
            for item in batch_items
        }

    class RecordingProvider(FakeAnswerProvider):
        def __init__(self, responses):
            super().__init__(responses)
            self.seen_chunk_sizes: list[int] = []

        def generate_chunk(self, *, items, feedback, failure_reasons, remaining_seconds):
            self.seen_chunk_sizes.append(len(items))
            return super().generate_chunk(
                items=items,
                feedback=feedback,
                failure_reasons=failure_reasons,
                remaining_seconds=remaining_seconds,
            )

    provider = RecordingProvider(responder)
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(make_request(items))

    assert [a.id for a in result.answers] == [f"q{index}" for index in range(1, 29)]
    assert result.missing == []
    assert set(provider.seen_chunk_sizes) <= {1, 3, 5}
    assert provider.seen_chunk_sizes.count(5) == 5
    assert provider.seen_chunk_sizes.count(3) == 1
    assert provider.calls == 8
    assert result.usage is not None
    assert result.usage.llmCalls == 8
    assert any(
        entry.get("q1", [""])[0].startswith("DeepSeek trả HTTP 502")
        for entry in provider.seen_feedback
    )


def test_execute_returns_partial_answers_when_one_chunk_is_unanswerable() -> None:
    items = [make_answer_item(f"q{index}") for index in range(1, 13)]
    responses = {
        item["id"]: (
            {"unanswerable": True}
            if item["id"] in ("q6", "q7")
            else make_valid_answer("Nhiều lựa chọn")
        )
        for item in items
    }
    provider = FakeAnswerProvider(responses)
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(make_request(items))

    assert [entry.id for entry in result.answers] == [
        f"q{index}" for index in range(1, 13) if index not in (6, 7)
    ]
    assert [entry.id for entry in result.missing] == ["q6", "q7"]
    assert all(
        entry.reason == "AI không đủ dữ kiện để giải; cần moderator nhập đáp án"
        for entry in result.missing
    )


def test_execute_returns_partial_when_explicit_call_cap_override_exhausted() -> None:
    items = [make_answer_item(f"q{index}") for index in range(1, 4)]
    provider = FakeAnswerProvider({})
    usecase = GenerateAnswersUsecase(
        provider=provider, max_regen_rounds=5, max_total_llm_calls=2
    )

    result = usecase.execute(make_request(items))

    assert result.answers == []
    assert [entry.id for entry in result.missing] == ["q1", "q2", "q3"]
    assert all(entry.reason == BUDGET_REASON for entry in result.missing)
    assert provider.calls == 2


def test_execute_reports_wall_clock_reason_for_unstarted_chunks() -> None:
    items = [make_answer_item(f"q{index}") for index in range(1, 29)]
    provider = FakeAnswerProvider({})

    def timeout_after_first(items, feedback, failure_reasons, remaining_seconds):
        raise AnswerBatchTimeout("Answer batch wall-clock budget exceeded")

    provider.generate_chunk = timeout_after_first
    usecase = GenerateAnswersUsecase(provider=provider, worker_options=(3,))

    result = usecase.execute(make_request(items))

    assert result.answers == []
    assert len(result.missing) == 28
    assert all(entry.reason == WALL_CLOCK_REASON for entry in result.missing)


def test_execute_keeps_batch_remaining_for_regeneration_without_chunk_cap() -> None:
    seen_remaining: list[float] = []

    def responder(items, feedback, call_number):
        if call_number == 1:
            return {item.id: None for item in items}
        return {item.id: make_valid_answer(item.type) for item in items}

    class RecordingProvider(FakeAnswerProvider):
        def generate_chunk(self, *, items, feedback, failure_reasons, remaining_seconds):
            seen_remaining.append(remaining_seconds)
            return super().generate_chunk(
                items=items,
                feedback=feedback,
                failure_reasons=failure_reasons,
                remaining_seconds=remaining_seconds,
            )

    provider = RecordingProvider(responder)
    usecase = GenerateAnswersUsecase(
        provider=provider, wall_timeout_seconds=200, min_call_seconds=45
    )

    result = usecase.execute(make_request([make_answer_item("q1")]))

    assert provider.calls == 2
    assert len(result.answers) == 1
    assert result.missing == []
    assert all(remaining > 120 for remaining in seen_remaining)


def test_request_dto_allows_more_than_50_items() -> None:
    items = [make_answer_item(f"q{index}") for index in range(1, 61)]

    assert len(make_request(items).requests) == 60


def test_resolve_chunk_workers_reserves_regeneration_headroom() -> None:
    assert resolve_chunk_workers(3) == 3
    assert resolve_chunk_workers(5) == 5
    assert resolve_chunk_workers(6) == 7
    assert resolve_chunk_workers(7) == 7
    assert resolve_chunk_workers(8) == 10
    assert resolve_chunk_workers(14) == 10
    assert resolve_chunk_workers(20) == 10


def test_settings_answer_defaults_and_dynamic_call_cap(monkeypatch) -> None:
    from app.config.settings import (
        AI_AGENT_ANSWER_MAX_REGEN_ROUNDS_ENV,
        AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS_ENV,
        AI_AGENT_ANSWER_MIN_CALL_SECONDS_ENV,
        Settings,
    )

    defaults = Settings(
        internal_api_key="internal",
        deepseek_api_key="deepseek",
        deepseek_base_url="https://example.test",
        deepseek_model="deepseek-flash",
        timeout_seconds=30.0,
        max_regen_rounds=2,
        max_total_llm_calls_per_batch=30,
    )
    assert defaults.answer_timeout_seconds == 120.0
    assert defaults.answer_batch_timeout_seconds == 285.0
    assert defaults.answer_min_call_seconds == 45.0
    assert defaults.answer_max_total_llm_calls is None
    assert defaults.answer_max_regen_rounds == 3

    monkeypatch.setenv("AI_AGENT_INTERNAL_API_KEY", "internal")
    monkeypatch.setenv("DEEPSEEK_API_KEY", "deepseek")
    monkeypatch.delenv(AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS_ENV, raising=False)
    monkeypatch.delenv(AI_AGENT_ANSWER_MIN_CALL_SECONDS_ENV, raising=False)
    monkeypatch.delenv(AI_AGENT_ANSWER_MAX_REGEN_ROUNDS_ENV, raising=False)
    assert Settings.from_env().answer_max_total_llm_calls is None
    assert Settings.from_env().answer_min_call_seconds == 45.0
    assert Settings.from_env().answer_max_regen_rounds == 3

    monkeypatch.setenv(AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS_ENV, "120")
    monkeypatch.setenv(AI_AGENT_ANSWER_MIN_CALL_SECONDS_ENV, "60")
    monkeypatch.setenv(AI_AGENT_ANSWER_MAX_REGEN_ROUNDS_ENV, "4")
    assert Settings.from_env().answer_max_total_llm_calls == 120
    assert Settings.from_env().answer_min_call_seconds == 60.0
    assert Settings.from_env().answer_max_regen_rounds == 4
