from fastapi.testclient import TestClient

from app.config.settings import Settings
from app.main import create_app
from tests.conftest import (
    AUTH_HEADERS,
    TEST_API_KEY,
    FakeProvider,
    make_question,
)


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


def make_settings() -> Settings:
    return Settings(
        internal_api_key=TEST_API_KEY,
        deepseek_api_key="test-deepseek-key",
        deepseek_base_url="https://example.test",
        deepseek_model="deepseek-chat",
        timeout_seconds=5.0,
        max_regen_rounds=2,
        max_total_llm_calls_per_batch=30,
    )


def test_post_generate_missing_question_returns_questions_and_usage_when_valid() -> None:
    class SmartProvider(FakeProvider):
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
            results = {
                slot_id: make_question(item, suffix=slot_id) for slot_id in slot_ids
            }
            usage = self._generate_usage()
            return results, usage

        def _generate_usage(self):
            from app.usecases.generation.services.llm import LLMUsage

            return LLMUsage(
                prompt_tokens=10,
                completion_tokens=20,
                total_tokens=30,
                cache_hit_tokens=1,
                model="deepseek-chat",
                calls=1,
            )

    client = TestClient(create_app(make_settings(), provider=SmartProvider()))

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
    assert body["usage"]["llmCalls"] == 2  # 1 generate + 1 blind-solve
    assert body["usage"]["promptTokens"] == 15
    assert body["usage"]["completionTokens"] == 25
    assert body["usage"]["totalTokens"] == 40
    assert body["usage"]["cacheHitTokens"] == 1


def test_post_generate_missing_question_returns_502_with_structured_detail_when_provider_fails() -> None:
    class FailingProvider(FakeProvider):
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
            raise RuntimeError("boom")

    client = TestClient(create_app(make_settings(), provider=FailingProvider()))

    response = client.post(
        "/ai/generate-missing-question", json=valid_payload(), headers=AUTH_HEADERS
    )

    assert response.status_code == 502
    detail = response.json()["detail"]
    assert detail["message"] == (
        "Không thể sinh đủ câu hỏi hợp lệ sau số vòng lặp cho phép"
    )
    assert len(detail["missing"]) == 1
    assert detail["missing"][0]["missing"] == 1
    assert "RuntimeError" in detail["missing"][0]["reason"]


def test_post_generate_missing_question_returns_502_structured_when_unsolvable() -> None:
    client = TestClient(
        create_app(
            make_settings(),
            provider=FakeProvider(solvable=False),
        )
    )

    response = client.post(
        "/ai/generate-missing-question", json=valid_payload(), headers=AUTH_HEADERS
    )

    assert response.status_code == 502
    detail = response.json()["detail"]
    assert detail["message"] == (
        "Không thể sinh đủ câu hỏi hợp lệ sau số vòng lặp cho phép"
    )
    assert detail["missing"][0]["chapterId"] == "chapter-1"
    assert detail["missing"][0]["lessonId"] == "lesson-1"
    assert detail["missing"][0]["questionType"] == "Nhiều lựa chọn"
    assert detail["missing"][0]["difficultyLevel"] == "Nhận biết"
    assert detail["missing"][0]["learningOutcome"] == "outcome-1"
    assert "ok" in detail["missing"][0]["reason"]


def test_post_generate_missing_question_returns_401_when_api_key_header_missing() -> None:
    client = TestClient(create_app(make_settings(), provider=FakeProvider()))
    response = client.post("/ai/generate-missing-question", json=valid_payload())
    assert response.status_code == 401


def test_post_generate_missing_question_returns_401_when_api_key_header_wrong() -> None:
    client = TestClient(create_app(make_settings(), provider=FakeProvider()))
    response = client.post(
        "/ai/generate-missing-question",
        json=valid_payload(),
        headers={"X-Internal-Api-Key": "wrong-key"},
    )
    assert response.status_code == 401


def test_post_generate_missing_question_returns_422_when_requests_empty() -> None:
    client = TestClient(create_app(make_settings(), provider=FakeProvider()))
    response = client.post(
        "/ai/generate-missing-question",
        json={"requests": []},
        headers=AUTH_HEADERS,
    )
    assert response.status_code == 422
