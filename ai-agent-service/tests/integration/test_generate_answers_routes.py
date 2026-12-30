from fastapi.testclient import TestClient

from app.config.settings import Settings
from app.main import create_app
from app.usecases.answer.services.provider import AnswerBatchTimeout
from tests.conftest import (
    AUTH_HEADERS,
    TEST_API_KEY,
    FakeAnswerProvider,
    FakeProvider,
    make_answer_item,
    make_valid_answer,
)


def make_client(answer_provider) -> TestClient:
    settings = Settings(
        internal_api_key=TEST_API_KEY,
        deepseek_api_key="test-deepseek-key",
        deepseek_base_url="https://example.test",
        deepseek_model="deepseek-flash",
        timeout_seconds=5.0,
        max_regen_rounds=2,
        max_total_llm_calls_per_batch=30,
    )
    return TestClient(
        create_app(settings, provider=FakeProvider(), answer_provider=answer_provider)
    )


def valid_payload() -> dict:
    item = make_answer_item()
    return {
        "requests": [item],
        "responses": {item["id"]: make_valid_answer()},
    }


def test_post_generate_answers_returns_answers_and_usage() -> None:
    payload = valid_payload()
    provider = FakeAnswerProvider(payload["responses"])
    client = make_client(provider)

    response = client.post(
        "/ai/generate-answers",
        json={"requests": payload["requests"]},
        headers=AUTH_HEADERS,
    )

    assert response.status_code == 200
    body = response.json()
    assert len(body["answers"]) == 1
    assert body["answers"][0]["id"] == "q1"
    assert body["answers"][0]["answer"]["choice"] == 1
    assert body["missing"] == []
    assert body["usage"]["llmCalls"] == 1
    assert body["usage"]["totalTokens"] == 30


def test_post_generate_answers_returns_200_with_missing_when_unanswerable() -> None:
    payload = valid_payload()
    provider = FakeAnswerProvider({"q1": {"unanswerable": True}})
    client = make_client(provider)

    response = client.post(
        "/ai/generate-answers",
        json={"requests": payload["requests"]},
        headers=AUTH_HEADERS,
    )

    assert response.status_code == 200
    body = response.json()
    assert body["answers"] == []
    assert body["missing"][0]["id"] == "q1"
    assert (
        body["missing"][0]["reason"]
        == "AI không đủ dữ kiện để giải; cần moderator nhập đáp án"
    )
    assert body["usage"]["llmCalls"] == 4


def test_post_generate_answers_returns_partial_answers_and_missing() -> None:
    items = [make_answer_item(f"q{index}") for index in range(1, 8)]
    responses = {
        item["id"]: (
            {"unanswerable": True}
            if item["id"] == "q6"
            else make_valid_answer()
        )
        for item in items
    }
    client = make_client(FakeAnswerProvider(responses))

    response = client.post(
        "/ai/generate-answers", json={"requests": items}, headers=AUTH_HEADERS
    )

    assert response.status_code == 200
    body = response.json()
    assert [entry["id"] for entry in body["answers"]] == [
        f"q{index}" for index in range(1, 8) if index != 6
    ]
    assert [entry["id"] for entry in body["missing"]] == ["q6"]
    assert body["usage"]["llmCalls"] >= 4


def test_post_generate_answers_returns_401_without_api_key() -> None:
    payload = valid_payload()
    client = make_client(FakeAnswerProvider({}))

    response = client.post("/ai/generate-answers", json={"requests": payload["requests"]})

    assert response.status_code == 401


def test_post_generate_answers_returns_422_when_requests_empty() -> None:
    client = make_client(FakeAnswerProvider({}))

    response = client.post(
        "/ai/generate-answers", json={"requests": []}, headers=AUTH_HEADERS
    )

    assert response.status_code == 422


def test_post_generate_answers_accepts_more_than_50_items_in_chunks() -> None:
    items = [make_answer_item(f"q{index}") for index in range(1, 56)]
    responses = {
        item["id"]: make_valid_answer("Nhiều lựa chọn") for item in items
    }
    client = make_client(FakeAnswerProvider(responses))

    response = client.post(
        "/ai/generate-answers", json={"requests": items}, headers=AUTH_HEADERS
    )

    assert response.status_code == 200
    body = response.json()
    assert [entry["id"] for entry in body["answers"]] == [item["id"] for item in items]
    assert body["missing"] == []
    assert body["usage"]["llmCalls"] == 11


def test_post_generate_answers_returns_partial_wall_clock_when_agent_times_out() -> None:
    class TimeoutProvider(FakeAnswerProvider):
        def generate_chunk(self, *, items, feedback, failure_reasons, remaining_seconds):
            raise AnswerBatchTimeout("Answer batch wall-clock budget exceeded")

    client = make_client(TimeoutProvider({}))
    items = [make_answer_item(f"q{index}") for index in range(1, 7)]

    response = client.post(
        "/ai/generate-answers", json={"requests": items}, headers=AUTH_HEADERS
    )

    assert response.status_code == 200
    body = response.json()
    assert body["answers"] == []
    assert len(body["missing"]) == 6
    assert all(
        entry["reason"] == "Hết ngân sách wall-clock của batch"
        for entry in body["missing"]
    )
