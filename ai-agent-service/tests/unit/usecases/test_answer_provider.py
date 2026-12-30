import json
import logging

import httpx

from app.usecases.answer.dto.generate_answers import GenerateAnswerRequestItem
from app.usecases.answer.services.provider import AnswerDeepSeekProvider


def make_item(item_id: str = "q1") -> GenerateAnswerRequestItem:
    return GenerateAnswerRequestItem.model_validate(
        {
            "id": item_id,
            "type": "Nhiều lựa chọn",
            "version": "1",
            "question": {
                "template": "Xem <img_0>",
                "variables": {"math": {}, "image": {"img_0": "media/a.png"}},
            },
            "options": [
                {"template": f"PA {i}", "variables": {"math": {}, "image": {}}}
                for i in range(4)
            ],
            "imageDataUrls": {"media/a.png": "data:image/png;base64,aGVsbG8="},
        }
    )


def deepseek_reply(
    ids: list[str] | None = None,
    finish_reason: str = "stop",
    content: str | None = None,
) -> dict:
    target_ids = ids or ["q1"]
    answers = [{"id": item_id, "answer": {"choice": 1}} for item_id in target_ids]
    return {
        "model": "deepseek-flash",
        "choices": [
            {
                "finish_reason": finish_reason,
                "message": {
                    "content": content or json.dumps({"answers": answers}, ensure_ascii=False)
                },
            }
        ],
        "usage": {
            "prompt_tokens": 10,
            "completion_tokens": 20,
            "total_tokens": 30,
            "prompt_cache_hit_tokens": 2,
        },
    }


def test_generate_chunk_sends_five_items_in_one_request_with_image_and_usage() -> None:
    captured: list[dict] = []
    items = [make_item(f"q{index}") for index in range(1, 6)]
    reasons: dict[str, str] = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured.append(json.loads(request.content))
        return httpx.Response(200, json=deepseek_reply([item.id for item in items]))

    provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="key",
        model="deepseek-flash",
        transport=httpx.MockTransport(handler),
    )

    raw, usage = provider.generate_chunk(
        items=items, feedback={}, failure_reasons=reasons, remaining_seconds=120.0
    )

    assert raw == {item.id: {"choice": 1} for item in items}
    assert reasons == {}
    assert usage.calls == 1
    assert usage.total_tokens == 30
    assert usage.cache_hit_tokens == 2
    assert usage.model == "deepseek-flash"
    assert len(captured) == 1
    assert captured[0]["max_tokens"] == 12288
    assert captured[0]["response_format"] == {"type": "json_object"}
    assert captured[0]["temperature"] == 0
    parts = captured[0]["messages"][0]["content"]
    instruction = parts[0]["text"]
    assert all(item.id in instruction for item in items)
    question_list = json.loads(parts[1]["text"].removeprefix("DANH SÁCH CÂU HỎI:\n"))
    assert [entry["id"] for entry in question_list] == [item.id for item in items]
    assert any(
        part.get("image_url", {}).get("url") == "data:image/png;base64,aGVsbG8="
        for part in parts
    )
    assert sum(1 for part in parts if part.get("type") == "image_url") == 5


def test_generate_chunk_caps_httpx_timeout_with_remaining_seconds() -> None:
    captured_timeouts: list[dict] = []

    def handler(request: httpx.Request) -> httpx.Response:
        captured_timeouts.append(dict(request.extensions["timeout"]))
        return httpx.Response(200, json=deepseek_reply())

    provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="key",
        model="deepseek-flash",
        transport=httpx.MockTransport(handler),
    )

    provider.generate_chunk(
        items=[make_item()],
        feedback={},
        failure_reasons={},
        remaining_seconds=20.0,
    )

    assert captured_timeouts[0]["read"] == 20.0
    assert captured_timeouts[0]["connect"] == 5.0
    assert captured_timeouts[0]["write"] == 10.0
    assert captured_timeouts[0]["pool"] == 5.0


def test_generate_chunk_returns_none_when_finish_reason_is_length() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(
            200, json=deepseek_reply(finish_reason="length", content='{"answers":')
        )

    provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="key",
        model="deepseek-flash",
        transport=httpx.MockTransport(handler),
    )
    reasons: dict[str, str] = {}

    raw, usage = provider.generate_chunk(
        items=[make_item()], feedback={}, failure_reasons=reasons, remaining_seconds=120.0
    )

    assert raw == {"q1": None}
    assert usage.calls == 1
    assert usage.total_tokens == 30
    assert reasons["q1"].startswith("AI chưa dừng bình thường (finish_reason=length)")


def test_generate_chunk_returns_none_when_json_invalid_or_http_error() -> None:
    reasons: dict[str, str] = {}
    provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="key",
        model="deepseek-flash",
        transport=httpx.MockTransport(
            lambda request: httpx.Response(200, json=deepseek_reply(content="not json"))
        ),
    )
    raw, usage = provider.generate_chunk(
        items=[make_item()], feedback={}, failure_reasons=reasons, remaining_seconds=120.0
    )
    assert raw == {"q1": None}
    assert usage.calls == 1
    assert reasons["q1"] == "AI trả JSON không hợp lệ"

    error_provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="key",
        model="deepseek-flash",
        transport=httpx.MockTransport(lambda request: httpx.Response(500)),
    )
    error_reasons: dict[str, str] = {}
    error_raw, error_usage = error_provider.generate_chunk(
        items=[make_item()],
        feedback={},
        failure_reasons=error_reasons,
        remaining_seconds=120.0,
    )
    assert error_raw == {"q1": None}
    assert error_usage.calls == 1
    assert error_reasons == {"q1": "DeepSeek trả HTTP 500"}


def test_generate_chunk_reports_upstream_http_status_and_timeout_reason(caplog) -> None:
    reasons: dict[str, str] = {}
    error_provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="secret-key",
        model="deepseek-flash",
        transport=httpx.MockTransport(lambda request: httpx.Response(502)),
    )

    with caplog.at_level(logging.WARNING, logger="app.usecases.answer.services.provider"):
        raw, usage = error_provider.generate_chunk(
            items=[make_item()],
            feedback={},
            failure_reasons=reasons,
            remaining_seconds=120.0,
        )

    assert raw == {"q1": None}
    assert usage.calls == 1
    assert reasons == {"q1": "DeepSeek trả HTTP 502"}
    assert "DeepSeek trả HTTP 502" in caplog.text
    assert "items=1" in caplog.text
    assert "secret-key" not in caplog.text
    assert "example.test" not in caplog.text
    assert "aGVsbG8=" not in caplog.text

    def timeout_handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ReadTimeout("timed out")

    timeout_provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="secret-key",
        model="deepseek-flash",
        transport=httpx.MockTransport(timeout_handler),
    )
    timeout_reasons: dict[str, str] = {}
    timeout_raw, _ = timeout_provider.generate_chunk(
        items=[make_item()],
        feedback={},
        failure_reasons=timeout_reasons,
        remaining_seconds=120.0,
    )

    assert timeout_raw == {"q1": None}
    assert timeout_reasons == {"q1": "DeepSeek lỗi kết nối/timeout (ReadTimeout)"}


def test_generate_chunk_maps_answers_by_id_and_reports_missing_or_duplicate_ids() -> None:
    items = [make_item(f"q{index}") for index in range(1, 4)]
    content = json.dumps(
        {
            "answers": [
                {"id": "q1", "answer": {"choice": 1}},
                {"id": "q1", "answer": {"choice": 2}},
                {"id": "q9", "answer": {"choice": 3}},
            ]
        }
    )
    provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="key",
        model="deepseek-flash",
        transport=httpx.MockTransport(
            lambda request: httpx.Response(200, json=deepseek_reply(content=content))
        ),
    )
    reasons: dict[str, str] = {}

    raw, usage = provider.generate_chunk(
        items=items, feedback={}, failure_reasons=reasons, remaining_seconds=120.0
    )

    assert raw == {"q1": None, "q2": None, "q3": None}
    assert usage.calls == 1
    assert reasons["q1"] == "AI trả id trùng trong chunk"
    assert reasons["q2"] == "AI thiếu đáp án cho id này"
    assert reasons["q3"] == "AI thiếu đáp án cho id này"
