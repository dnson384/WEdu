import json
import logging

import httpx
import pytest

from app.usecases.generation.dto.generate_missing_question import (
    AIQuestionResponse,
    GenerateMissingQuestionRequestItem,
)
from app.usecases.generation.services.provider import (
    DeepSeekProvider,
    QuestionBatchTimeout,
)


def make_item(
    *,
    chapter_id: str = "chapter-1",
    question_type: str = "Nhiều lựa chọn",
) -> GenerateMissingQuestionRequestItem:
    return GenerateMissingQuestionRequestItem(
        numberOfQuestions=1,
        chapterId=chapter_id,
        chapter="Chương 1",
        lessonId="lesson-1",
        lesson="Bài 1",
        exerciseType="Bài tập",
        questionType=question_type,
        difficultyLevel="Nhận biết",
        learningOutcome="outcome-1",
        existingQuestions=[],
    )


def question_entry(
    item: GenerateMissingQuestionRequestItem,
    slot_id: str,
    *,
    template: str | None = None,
) -> dict:
    question_template = template or f"Câu hỏi {slot_id} <math_0>"
    options = []
    if item.questionType in ("Nhiều lựa chọn", "Đúng sai"):
        options = [
            {
                "template": f"PA {slot_id}-{index} <math_0>",
                "variables": {"math": {"math_0": "x"}, "image": {}},
            }
            for index in range(4)
        ]
    return {
        "id": slot_id,
        "chapterId": item.chapterId,
        "lessonId": item.lessonId,
        "exerciseType": item.exerciseType,
        "difficultyLevel": item.difficultyLevel,
        "learningOutcome": item.learningOutcome,
        "questionType": item.questionType,
        "question": {
            "template": question_template,
            "variables": {"math": {"math_0": "x"}, "image": {}},
        },
        "options": options,
    }


def deepseek_reply(
    content: str,
    *,
    finish_reason: str = "stop",
    model: str = "deepseek-chat",
) -> dict:
    return {
        "model": model,
        "choices": [
            {
                "finish_reason": finish_reason,
                "message": {"content": content},
            }
        ],
        "usage": {
            "prompt_tokens": 10,
            "completion_tokens": 20,
            "total_tokens": 30,
            "prompt_cache_hit_tokens": 2,
        },
    }


def make_provider(handler, *, api_key: str = "key") -> DeepSeekProvider:
    return DeepSeekProvider(
        base_url="https://example.test",
        api_key=api_key,
        model="deepseek-chat",
        transport=httpx.MockTransport(handler),
    )


def test_generate_chunk_sends_slots_feedback_and_existing_questions() -> None:
    captured: list[dict] = []
    item = make_item()
    slots = ["r0-q0", "r0-q1"]
    reasons: dict[str, str] = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured.append(json.loads(request.content))
        content = json.dumps(
            {
                "questions": [
                    question_entry(item, slot_id) for slot_id in slots
                ]
            },
            ensure_ascii=False,
        )
        return httpx.Response(200, json=deepseek_reply(content))

    provider = make_provider(handler)
    raw, usage = provider.generate_chunk(
        item=item,
        slot_ids=slots,
        forbidden_keys=[{"template": "old <math_0>", "variables": None}],
        feedback={"r0-q0": [], "r0-q1": ["question template must not be blank"]},
        failure_reasons=reasons,
        remaining_seconds=120.0,
    )

    assert set(raw) == set(slots)
    assert all(isinstance(value, AIQuestionResponse) for value in raw.values())
    assert reasons == {}
    assert usage.calls == 1
    assert usage.total_tokens == 30
    assert usage.cache_hit_tokens == 2
    assert usage.model == "deepseek-chat"
    assert len(captured) == 1
    body = captured[0]
    assert body["max_tokens"] == 12288
    assert body["response_format"] == {"type": "json_object"}
    assert body["temperature"] == 0.2
    prompt = body["messages"][0]["content"]
    assert "r0-q0" in prompt
    assert "r0-q1" in prompt
    assert "question template must not be blank" in prompt
    assert "old <math_0>" in prompt


def test_generate_chunk_caps_httpx_timeout_with_remaining_seconds() -> None:
    captured_timeouts: list[dict] = []
    item = make_item()

    def handler(request: httpx.Request) -> httpx.Response:
        captured_timeouts.append(dict(request.extensions["timeout"]))
        content = json.dumps({"questions": [question_entry(item, "r0-q0")]})
        return httpx.Response(200, json=deepseek_reply(content))

    provider = make_provider(handler)
    provider.generate_chunk(
        item=item,
        slot_ids=["r0-q0"],
        forbidden_keys=[],
        feedback={},
        failure_reasons={},
        remaining_seconds=20.0,
    )

    assert captured_timeouts[0]["read"] == 20.0
    assert captured_timeouts[0]["connect"] == 5.0
    assert captured_timeouts[0]["write"] == 10.0
    assert captured_timeouts[0]["pool"] == 5.0


def test_generate_chunk_raises_timeout_when_remaining_seconds_not_positive() -> None:
    item = make_item()
    called = False

    def handler(request: httpx.Request) -> httpx.Response:
        nonlocal called
        called = True
        return httpx.Response(500)

    provider = make_provider(handler)

    with pytest.raises(QuestionBatchTimeout):
        provider.generate_chunk(
            item=item,
            slot_ids=["r0-q0"],
            forbidden_keys=[],
            feedback={},
            failure_reasons={},
            remaining_seconds=0.0,
        )

    assert called is False


def test_generate_chunk_returns_none_on_finish_reason_length() -> None:
    item = make_item()
    reasons: dict[str, str] = {}
    provider = make_provider(
        lambda request: httpx.Response(
            200,
            json=deepseek_reply('{"questions":', finish_reason="length"),
        )
    )

    raw, usage = provider.generate_chunk(
        item=item,
        slot_ids=["r0-q0"],
        forbidden_keys=[],
        feedback={},
        failure_reasons=reasons,
        remaining_seconds=120.0,
    )

    assert raw == {"r0-q0": None}
    assert usage.calls == 1
    assert usage.total_tokens == 30
    assert reasons["r0-q0"].startswith(
        "AI chưa dừng bình thường (finish_reason=length)"
    )


def test_generate_chunk_returns_none_on_invalid_json_or_http_error() -> None:
    item = make_item()
    reasons: dict[str, str] = {}
    provider = make_provider(
        lambda request: httpx.Response(200, json=deepseek_reply("not json"))
    )

    raw, usage = provider.generate_chunk(
        item=item,
        slot_ids=["r0-q0"],
        forbidden_keys=[],
        feedback={},
        failure_reasons=reasons,
        remaining_seconds=120.0,
    )

    assert raw == {"r0-q0": None}
    assert usage.calls == 1
    assert reasons["r0-q0"] == "AI trả JSON không hợp lệ"

    error_reasons: dict[str, str] = {}
    error_provider = make_provider(
        lambda request: httpx.Response(500)
    )
    error_raw, error_usage = error_provider.generate_chunk(
        item=item,
        slot_ids=["r0-q0"],
        forbidden_keys=[],
        feedback={},
        failure_reasons=error_reasons,
        remaining_seconds=120.0,
    )

    assert error_raw == {"r0-q0": None}
    assert error_usage.calls == 1
    assert error_reasons == {"r0-q0": "DeepSeek trả HTTP 500"}


def test_generate_chunk_logs_safe_metadata_on_http_error_and_timeout(caplog) -> None:
    item = make_item()
    reasons: dict[str, str] = {}
    provider = make_provider(
        lambda request: httpx.Response(502), api_key="secret-key"
    )

    with caplog.at_level(
        logging.WARNING,
        logger="app.usecases.generation.services.provider",
    ):
        raw, usage = provider.generate_chunk(
            item=item,
            slot_ids=["r0-q0"],
            forbidden_keys=[],
            feedback={},
            failure_reasons=reasons,
            remaining_seconds=120.0,
        )

    assert raw == {"r0-q0": None}
    assert usage.calls == 1
    assert reasons == {"r0-q0": "DeepSeek trả HTTP 502"}
    assert "DeepSeek trả HTTP 502" in caplog.text
    assert "items=1" in caplog.text
    assert "secret-key" not in caplog.text
    assert "example.test" not in caplog.text
    assert "Câu hỏi" not in caplog.text
    assert "Authorization" not in caplog.text

    def timeout_handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ReadTimeout("timed out")

    timeout_reasons: dict[str, str] = {}
    timeout_provider = make_provider(timeout_handler, api_key="secret-key")
    timeout_raw, timeout_usage = timeout_provider.generate_chunk(
        item=item,
        slot_ids=["r0-q0"],
        forbidden_keys=[],
        feedback={},
        failure_reasons=timeout_reasons,
        remaining_seconds=120.0,
    )

    assert timeout_raw == {"r0-q0": None}
    assert timeout_usage.calls == 1
    assert timeout_reasons == {
        "r0-q0": "DeepSeek lỗi kết nối/timeout (ReadTimeout)"
    }


def test_generate_chunk_reports_duplicate_missing_and_invalid_slots() -> None:
    item = make_item()
    slots = ["r0-q0", "r0-q1", "r0-q2"]
    content = json.dumps(
        {
            "questions": [
                question_entry(item, "r0-q0"),
                question_entry(item, "r0-q0", template="Câu khác <math_0>"),
                {"id": "r0-q2"},
                question_entry(item, "unknown"),
            ]
        },
        ensure_ascii=False,
    )
    reasons: dict[str, str] = {}
    provider = make_provider(
        lambda request: httpx.Response(200, json=deepseek_reply(content))
    )

    raw, usage = provider.generate_chunk(
        item=item,
        slot_ids=slots,
        forbidden_keys=[],
        feedback={},
        failure_reasons=reasons,
        remaining_seconds=120.0,
    )

    assert raw == {slot_id: None for slot_id in slots}
    assert usage.calls == 1
    assert reasons == {
        "r0-q0": "AI trả id trùng trong chunk",
        "r0-q1": "AI thiếu câu hỏi cho id này",
        "r0-q2": "AI trả câu hỏi không đúng cấu trúc",
    }


def test_solve_candidates_batches_slots_and_maps_results() -> None:
    item = make_item()
    candidates = {
        "r0-q0": AIQuestionResponse.model_validate(
            {key: value for key, value in question_entry(item, "r0-q0").items() if key != "id"}
        ),
        "r0-q1": AIQuestionResponse.model_validate(
            {key: value for key, value in question_entry(item, "r0-q1").items() if key != "id"}
        ),
    }
    captured: list[dict] = []

    def handler(request: httpx.Request) -> httpx.Response:
        captured.append(json.loads(request.content))
        content = json.dumps(
            {
                "results": [
                    {"id": "r0-q0", "solvable": True, "reason": "ok"},
                    {"id": "r0-q1", "solvable": False, "reason": "thiếu dữ kiện"},
                ]
            },
            ensure_ascii=False,
        )
        return httpx.Response(200, json=deepseek_reply(content))

    provider = make_provider(handler)
    results, usage = provider.solve_candidates(
        candidates=candidates, remaining_seconds=120.0
    )

    assert results == {
        "r0-q0": (True, "ok"),
        "r0-q1": (False, "thiếu dữ kiện"),
    }
    assert usage.calls == 1
    assert usage.total_tokens == 30
    assert len(captured) == 1
    assert captured[0]["max_tokens"] == 12288
    prompt = captured[0]["messages"][0]["content"]
    assert "r0-q0" in prompt
    assert "r0-q1" in prompt
    assert "Câu hỏi r0-q0" in prompt


def test_solve_candidates_reports_missing_duplicate_invalid_and_http_failures() -> None:
    item = make_item()
    candidates = {
        slot_id: AIQuestionResponse.model_validate(
            {
                key: value
                for key, value in question_entry(item, slot_id).items()
                if key != "id"
            }
        )
        for slot_id in ("r0-q0", "r0-q1", "r0-q2")
    }
    content = json.dumps(
        {
            "results": [
                {"id": "r0-q0", "solvable": True, "reason": "ok"},
                {"id": "r0-q0", "solvable": False, "reason": "duplicate"},
                {"id": "r0-q2", "solvable": "yes", "reason": "bad type"},
                {"id": "unknown", "solvable": True, "reason": "ok"},
            ]
        },
        ensure_ascii=False,
    )
    provider = make_provider(
        lambda request: httpx.Response(200, json=deepseek_reply(content))
    )

    results, _ = provider.solve_candidates(
        candidates=candidates, remaining_seconds=120.0
    )

    assert results == {
        "r0-q0": (False, "AI trả id trùng trong blind-solve"),
        "r0-q1": (False, "AI thiếu kết quả blind-solve cho id này"),
        "r0-q2": (False, "AI trả kết quả blind-solve không hợp lệ"),
    }

    error_provider = make_provider(lambda request: httpx.Response(503))
    error_results, error_usage = error_provider.solve_candidates(
        candidates=candidates, remaining_seconds=120.0
    )

    assert error_usage.calls == 1
    assert set(error_results) == set(candidates)
    assert all(result == (False, "DeepSeek trả HTTP 503") for result in error_results.values())
