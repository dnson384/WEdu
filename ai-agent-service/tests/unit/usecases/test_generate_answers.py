import pytest
from fastapi import HTTPException
from pydantic import ValidationError

from app.usecases.answer.dto.generate_answers import (
    GenerateAnswersRequest,
    GenerateAnswerRequestItem,
)
from app.usecases.answer.generate_answers import GenerateAnswersUsecase
from app.usecases.answer.services.provider import AnswerBatchTimeout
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
    responses = {
        item["id"]: {
            "answer": make_valid_answer(item["type"]),
        }
        for item in items
    }
    provider = FakeAnswerProvider(responses)
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(GenerateAnswersRequest.model_validate({"requests": items}))

    assert [a.id for a in result.answers] == ["q1", "q2", "q3"]
    assert result.answers[0].answer.choice == 1
    assert result.answers[1].answer.statements == [True, False, True, False]
    assert result.answers[2].answer.numericValue == 9.8
    assert provider.calls == 1
    assert result.usage is not None
    assert result.usage.llmCalls == 1
    assert result.usage.totalTokens == 30
    assert result.usage.model == "test-model"


def test_execute_regenerates_only_invalid_items_with_feedback() -> None:
    bad = make_valid_answer("Nhiều lựa chọn")
    bad["choice"] = 99
    responses = {
        "q1": {"answer": bad},
        "q2": {"answer": make_valid_answer("Nhiều lựa chọn")},
    }

    def responder(items, feedback, call_number):
        if call_number == 1:
            return {item.id: responses.get(item.id) for item in items}
        return {item.id: {"answer": make_valid_answer("Nhiều lựa chọn")} for item in items}

    provider = FakeAnswerProvider(responder)
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(
        make_request([make_answer_item("q1"), make_answer_item("q2")])
    )

    assert provider.calls == 2
    assert [a.id for a in result.answers] == ["q1", "q2"]
    assert provider.seen_feedback[1]["q1"]
    assert not provider.seen_feedback[1]["q2"]
    assert result.usage is not None
    assert result.usage.llmCalls == 2
    assert result.usage.totalTokens == 60


def test_execute_rejects_unanswerable_after_regen_rounds_without_partial() -> None:
    provider = FakeAnswerProvider({"q1": {"unanswerable": True}})
    usecase = GenerateAnswersUsecase(provider=provider, max_regen_rounds=2)

    with pytest.raises(HTTPException) as exc:
        usecase.execute(make_request())

    assert exc.value.status_code == 502
    assert exc.value.detail["missing"][0]["id"] == "q1"
    assert provider.calls == 3


def test_execute_fails_fast_when_batch_timeout() -> None:
    class TimeoutProvider(FakeAnswerProvider):
        def generate_answers(self, *, items, feedback, failure_reasons=None):
            raise AnswerBatchTimeout("Answer batch wall-clock budget exceeded")

    provider = TimeoutProvider()
    usecase = GenerateAnswersUsecase(provider=provider)

    with pytest.raises(HTTPException) as exc:
        usecase.execute(make_request())

    assert exc.value.status_code == 502
    assert "wall-clock" in exc.value.detail["message"]


def test_execute_fails_fast_when_llm_call_budget_exceeded() -> None:
    provider = FakeAnswerProvider({})
    usecase = GenerateAnswersUsecase(
        provider=provider, max_regen_rounds=5, max_total_llm_calls=2
    )

    with pytest.raises(HTTPException) as exc:
        usecase.execute(make_request())

    assert exc.value.status_code == 502
    assert "giới hạn" in exc.value.detail["message"]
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
            return {"q1": {"answer": bad}}
        good = make_valid_answer("Nhiều lựa chọn")
        good["content"] = {
            "template": "Chọn <math_0> <img_0>",
            "variables": {"math": {"math_0": "F=ma"}, "image": {"img_0": "media/a.png"}},
        }
        return {"q1": {"answer": good}}

    provider = FakeAnswerProvider(responder)
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(make_request([item]))

    assert provider.calls == 2
    assert result.answers[0].answer.content.variables.image == {"img_0": "media/a.png"}


def test_execute_rejects_malformed_content_placeholder() -> None:
    item = make_answer_item("q1", "Trả lời ngắn")
    bad = make_valid_answer("Trả lời ngắn")
    bad["content"] = {
        "template": "Tính <math_bad>",
        "variables": {"math": {}, "image": {}},
    }
    provider = FakeAnswerProvider({"q1": {"answer": bad}})
    usecase = GenerateAnswersUsecase(provider=provider, max_regen_rounds=0)

    with pytest.raises(HTTPException) as exc:
        usecase.execute(make_request([item]))

    assert exc.value.status_code == 502


def test_execute_rejects_short_answer_without_accepted_or_numeric() -> None:
    item = make_answer_item("q1", "Trả lời ngắn")
    bad = {
        "accepted": None,
        "content": {
            "template": "Tính <math_0>",
            "variables": {"math": {"math_0": "x"}, "image": {}},
        },
    }
    provider = FakeAnswerProvider({"q1": {"answer": bad}})
    usecase = GenerateAnswersUsecase(provider=provider, max_regen_rounds=0)

    with pytest.raises(HTTPException) as exc:
        usecase.execute(make_request([item]))

    assert exc.value.status_code == 502


def test_execute_uses_dynamic_call_cap_for_28_items_with_regen() -> None:
    items = [make_answer_item(f"q{index}") for index in range(1, 29)]

    def responder(batch_items, feedback, call_number):
        if call_number == 1:
            return {
                item.id: (
                    None
                    if item.id in ("q1", "q2", "q3")
                    else {"answer": make_valid_answer(item.type)}
                )
                for item in batch_items
            }
        return {
            item.id: {"answer": make_valid_answer(item.type)} for item in batch_items
        }

    provider = FakeAnswerProvider(responder)
    usecase = GenerateAnswersUsecase(provider=provider)

    result = usecase.execute(make_request(items))

    assert provider.calls == 2
    assert len(result.answers) == 28
    assert provider.seen_feedback[1]["q1"][0].startswith("DeepSeek trả HTTP 502")
    assert result.usage is not None
    assert result.usage.llmCalls == 2


def test_execute_respects_explicit_call_cap_override() -> None:
    items = [make_answer_item(f"q{index}") for index in range(1, 29)]

    def responder(batch_items, feedback, call_number):
        return {
            item.id: (
                None
                if call_number == 1 and item.id in ("q1", "q2", "q3")
                else {"answer": make_valid_answer(item.type)}
            )
            for item in batch_items
        }

    class PerItemUsageProvider(FakeAnswerProvider):
        def generate_answers(self, *, items, feedback, failure_reasons=None):
            raw, usage = super().generate_answers(
                items=items, feedback=feedback, failure_reasons=failure_reasons
            )
            usage.calls = len(items)
            return raw, usage

    provider = PerItemUsageProvider(responder)
    usecase = GenerateAnswersUsecase(provider=provider, max_total_llm_calls=30)

    with pytest.raises(HTTPException) as exc:
        usecase.execute(make_request(items))

    assert exc.value.status_code == 502
    assert "giới hạn" in exc.value.detail["message"]
    assert provider.calls == 1


def test_settings_answer_max_total_llm_calls_dynamic_by_default(monkeypatch) -> None:
    from app.config.settings import AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS_ENV, Settings

    monkeypatch.setenv("AI_AGENT_INTERNAL_API_KEY", "internal")
    monkeypatch.setenv("DEEPSEEK_API_KEY", "deepseek")
    monkeypatch.delenv(AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS_ENV, raising=False)

    assert Settings.from_env().answer_max_total_llm_calls is None

    monkeypatch.setenv(AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS_ENV, "120")
    assert Settings.from_env().answer_max_total_llm_calls == 120
