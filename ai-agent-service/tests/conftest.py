import os

os.environ.setdefault("AI_AGENT_INTERNAL_API_KEY", "test-internal-key")
os.environ.setdefault("DEEPSEEK_API_KEY", "test-deepseek-key")

import pytest
from fastapi.testclient import TestClient

from app.config.settings import Settings
from app.main import create_app
from app.usecases.generation.dto.generate_missing_question import (
    AIQuestionResponse,
    ContentDTO,
    VariablesDTO,
)
from app.usecases.generation.services.llm import LLMUsage

TEST_API_KEY = "test-internal-key"
AUTH_HEADERS = {"X-Internal-Api-Key": TEST_API_KEY}


class FakeAnswerProvider:
    def __init__(self, responses=None):
        self.responses = responses or {}
        self.calls = 0
        self.seen_feedback: list[dict[str, list[str]]] = []

    def generate_chunk(self, *, items, feedback, failure_reasons, remaining_seconds):
        self.calls += 1
        self.seen_feedback.append(dict(feedback))
        if callable(self.responses):
            raw = self.responses(items, feedback, self.calls)
        else:
            raw = {item.id: self.responses.get(item.id) for item in items}
        if failure_reasons is not None:
            for item_id, value in raw.items():
                if value is None:
                    failure_reasons[item_id] = f"DeepSeek trả HTTP 502 (giả lập {self.calls})"
        usage = LLMUsage(
            prompt_tokens=10,
            completion_tokens=20,
            total_tokens=30,
            cache_hit_tokens=1,
            model="test-model",
            calls=1,
        )
        return raw, usage


class FakeProvider:
    def __init__(self, questions=None, solvable=True):
        self.questions = questions or []
        self.solvable = solvable
        self.generate_calls = 0
        self.solve_calls = 0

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
        results = {slot_id: make_question(item, suffix=slot_id) for slot_id in slot_ids}
        usage = LLMUsage(
            prompt_tokens=10,
            completion_tokens=20,
            total_tokens=30,
            cache_hit_tokens=1,
            model="deepseek-chat",
            calls=1,
        )
        return results, usage

    def solve_candidates(self, *, candidates, remaining_seconds):
        self.solve_calls += 1
        results = {slot_id: (self.solvable, "ok") for slot_id in candidates}
        usage = LLMUsage(
            prompt_tokens=5,
            completion_tokens=5,
            total_tokens=10,
            model="deepseek-chat",
            calls=1,
        )
        return results, usage


def make_question(item, suffix="1"):
    template = f"Câu hỏi {suffix} <math_0>"
    options = []
    if item.questionType in ("Nhiều lựa chọn", "Đúng sai"):
        for i in range(4):
            options.append(
                ContentDTO(
                    template=f"PA {suffix}-{i} <math_0>",
                    variables=VariablesDTO(math={"math_0": "x"}, image={}),
                )
            )
    return AIQuestionResponse(
        chapterId=item.chapterId,
        lessonId=item.lessonId,
        exerciseType=item.exerciseType,
        difficultyLevel=item.difficultyLevel,
        learningOutcome=item.learningOutcome,
        questionType=item.questionType,
        question=ContentDTO(
            template=template,
            variables=VariablesDTO(math={"math_0": "x"}, image={}),
        ),
        options=options,
    )


def make_answer_item(
    item_id: str = "q1",
    question_type: str = "Nhiều lựa chọn",
    image_key: str | None = None,
) -> dict:
    image = {} if image_key is None else {"img_0": image_key}
    question = {
        "template": "Tính lực <math_0>" + (" <img_0>" if image_key else ""),
        "variables": {"math": {"math_0": "F"}, "image": image},
    }
    options = []
    if question_type in ("Nhiều lựa chọn", "Đúng sai"):
        options = [
            {
                "template": f"PA {i} <math_0>",
                "variables": {"math": {"math_0": str(i)}, "image": {}},
            }
            for i in range(4)
        ]
    data_urls = (
        {image_key: "data:image/png;base64,aGVsbG8="} if image_key else {}
    )
    return {
        "id": item_id,
        "type": question_type,
        "version": "1",
        "question": question,
        "options": options,
        "imageDataUrls": data_urls,
    }


def make_valid_answer(question_type: str = "Nhiều lựa chọn") -> dict:
    if question_type == "Nhiều lựa chọn":
        return {
            "choice": 1,
            "content": {
                "template": "Chọn <math_0>",
                "variables": {"math": {"math_0": "F=ma"}, "image": {}},
            },
        }
    if question_type == "Đúng sai":
        return {
            "statements": [True, False, True, False],
            "content": {
                "template": "Xét <math_0>",
                "variables": {"math": {"math_0": "F=ma"}, "image": {}},
            },
        }
    return {
        "numericValue": 9.8,
        "tolerance": 0.1,
        "unit": "m/s2",
        "content": {
            "template": "Tính <math_0>",
            "variables": {"math": {"math_0": "g=9.8"}, "image": {}},
        },
    }


@pytest.fixture()
def client() -> TestClient:
    settings = Settings(
        internal_api_key=TEST_API_KEY,
        deepseek_api_key="test-deepseek-key",
        deepseek_base_url="https://example.test",
        deepseek_model="deepseek-chat",
        timeout_seconds=5.0,
        max_regen_rounds=2,
        max_total_llm_calls_per_batch=30,
    )
    provider = FakeProvider(questions=[])
    return TestClient(create_app(settings, provider=provider))
