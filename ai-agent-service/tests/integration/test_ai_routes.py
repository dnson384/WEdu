import pytest
from fastapi.testclient import TestClient

from app.config.settings import Settings
from app.main import create_app
from tests.conftest import AUTH_HEADERS, TEST_API_KEY, FakeProvider, make_question


def valid_payload() -> dict:
    return {
        "requests": [
            {
                "numberOfQuestions": 1,
                "chapterId": "chapter-1",
                "chapter": "Chương 1",
                "lessonId": "lesson-1",
                "lesson": "Bài 1",
                "exerciseType": "Bài tập",
                "questionType": "Nhiều lựa chọn",
                "difficultyLevel": "Nhận biết",
                "learningOutcome": "outcome-1",
                "existingQuestions": [],
            }
        ]
    }


def test_post_generate_missing_question_returns_questions_and_usage_when_valid(
    monkeypatch,
) -> None:
    # Build app with provider that will be populated after seeing request via closure is hard;
    # instead make a provider that generates based on item.
    class SmartProvider(FakeProvider):
        def generate_questions(self, *, item, count, forbidden_keys, feedback):
            self.generate_calls += 1
            return [make_question(item, suffix=str(i + 1)) for i in range(count)], {
                "prompt_tokens": 10,
                "completion_tokens": 20,
                "total_tokens": 30,
                "prompt_cache_hit_tokens": 1,
            }, "deepseek-chat"

    settings = Settings(
        internal_api_key=TEST_API_KEY,
        deepseek_api_key="test-deepseek-key",
        deepseek_base_url="https://example.test",
        deepseek_model="deepseek-chat",
        timeout_seconds=5.0,
        max_regen_rounds=2,
        max_total_llm_calls_per_batch=30,
    )
    client = TestClient(create_app(settings, provider=SmartProvider()))

    response = client.post(
        "/ai/generate-missing-question", json=valid_payload(), headers=AUTH_HEADERS
    )

    assert response.status_code == 200
    body = response.json()
    assert len(body["questions"]) == 1
    q = body["questions"][0]
    assert q["chapterId"] == "chapter-1"
    assert q["questionType"] == "Nhiều lựa chọn"
    assert len(q["options"]) == 4
    assert body["usage"]["llmCalls"] == 2  # 1 generate + 1 solve
    assert body["usage"]["promptTokens"] == 15
    assert body["usage"]["totalTokens"] == 40


def test_post_generate_missing_question_returns_502_when_provider_fails() -> None:
    class FailingProvider(FakeProvider):
        def generate_questions(self, *, item, count, forbidden_keys, feedback):
            self.generate_calls += 1
            raise RuntimeError("boom")

    settings = Settings(
        internal_api_key=TEST_API_KEY,
        deepseek_api_key="test-deepseek-key",
        deepseek_base_url="https://example.test",
        deepseek_model="deepseek-chat",
        timeout_seconds=5.0,
        max_regen_rounds=2,
        max_total_llm_calls_per_batch=30,
    )
    client = TestClient(create_app(settings, provider=FailingProvider()))

    response = client.post(
        "/ai/generate-missing-question", json=valid_payload(), headers=AUTH_HEADERS
    )

    assert response.status_code == 502


def test_post_generate_missing_question_returns_401_when_api_key_header_missing() -> None:
    settings = Settings(
        internal_api_key=TEST_API_KEY,
        deepseek_api_key="test-deepseek-key",
        deepseek_base_url="https://example.test",
        deepseek_model="deepseek-chat",
        timeout_seconds=5.0,
        max_regen_rounds=2,
        max_total_llm_calls_per_batch=30,
    )
    client = TestClient(create_app(settings, provider=FakeProvider()))
    response = client.post("/ai/generate-missing-question", json=valid_payload())
    assert response.status_code == 401


def test_post_generate_missing_question_returns_401_when_api_key_header_wrong() -> None:
    settings = Settings(
        internal_api_key=TEST_API_KEY,
        deepseek_api_key="test-deepseek-key",
        deepseek_base_url="https://example.test",
        deepseek_model="deepseek-chat",
        timeout_seconds=5.0,
        max_regen_rounds=2,
        max_total_llm_calls_per_batch=30,
    )
    client = TestClient(create_app(settings, provider=FakeProvider()))
    response = client.post(
        "/ai/generate-missing-question",
        json=valid_payload(),
        headers={"X-Internal-Api-Key": "wrong-key"},
    )
    assert response.status_code == 401


def test_post_generate_missing_question_returns_422_when_requests_empty() -> None:
    settings = Settings(
        internal_api_key=TEST_API_KEY,
        deepseek_api_key="test-deepseek-key",
        deepseek_base_url="https://example.test",
        deepseek_model="deepseek-chat",
        timeout_seconds=5.0,
        max_regen_rounds=2,
        max_total_llm_calls_per_batch=30,
    )
    client = TestClient(create_app(settings, provider=FakeProvider()))
    response = client.post(
        "/ai/generate-missing-question",
        json={"requests": []},
        headers=AUTH_HEADERS,
    )
    assert response.status_code == 422
