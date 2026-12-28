from fastapi.testclient import TestClient

from app.config.settings import Settings
from app.main import create_app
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
        "responses": {item["id"]: {"answer": make_valid_answer()}},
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
    assert body["usage"]["llmCalls"] == 1
    assert body["usage"]["totalTokens"] == 30


def test_post_generate_answers_returns_502_when_unanswerable() -> None:
    payload = valid_payload()
    provider = FakeAnswerProvider({"q1": {"unanswerable": True}})
    client = make_client(provider)

    response = client.post(
        "/ai/generate-answers",
        json={"requests": payload["requests"]},
        headers=AUTH_HEADERS,
    )

    assert response.status_code == 502
    assert response.json()["detail"]["missing"][0]["id"] == "q1"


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
