import json
import logging

import httpx

from app.usecases.answer.dto.generate_answers import GenerateAnswerRequestItem
from app.usecases.answer.services.provider import AnswerDeepSeekProvider


def make_item() -> GenerateAnswerRequestItem:
    return GenerateAnswerRequestItem.model_validate(
        {
            "id": "q1",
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


def deepseek_reply(finish_reason: str = "stop", content: str | None = None) -> dict:
    return {
        "model": "deepseek-flash",
        "choices": [
            {
                "finish_reason": finish_reason,
                "message": {"content": content or json.dumps({"answer": {"choice": 1}})},
            }
        ],
        "usage": {
            "prompt_tokens": 10,
            "completion_tokens": 20,
            "total_tokens": 30,
            "prompt_cache_hit_tokens": 2,
        },
    }


def test_generate_answers_sends_image_data_url_and_counts_usage() -> None:
    captured: list[dict] = []

    def handler(request: httpx.Request) -> httpx.Response:
        captured.append(json.loads(request.content))
        return httpx.Response(200, json=deepseek_reply())

    provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="key",
        model="deepseek-flash",
        transport=httpx.MockTransport(handler),
    )

    raw, usage = provider.generate_answers(items=[make_item()], feedback={})

    assert raw == {"q1": {"answer": {"choice": 1}}}
    assert usage.calls == 1
    assert usage.total_tokens == 30
    assert usage.cache_hit_tokens == 2
    assert usage.model == "deepseek-flash"
    parts = captured[0]["messages"][0]["content"]
    assert any(part.get("type") == "image_url" for part in parts)
    assert any(
        part.get("image_url", {}).get("url") == "data:image/png;base64,aGVsbG8="
        for part in parts
    )
    assert captured[0]["response_format"] == {"type": "json_object"}
    assert captured[0]["max_tokens"] >= 4096


def test_generate_answers_returns_none_when_finish_reason_is_length() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(
            200, json=deepseek_reply(finish_reason="length", content='{"answer":')
        )

    provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="key",
        model="deepseek-flash",
        transport=httpx.MockTransport(handler),
    )

    raw, usage = provider.generate_answers(items=[make_item()], feedback={})

    assert raw == {"q1": None}
    assert usage.calls == 1
    assert usage.total_tokens == 30


def test_generate_answers_returns_none_when_json_invalid_or_http_error() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json=deepseek_reply(content="not json"))

    provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="key",
        model="deepseek-flash",
        transport=httpx.MockTransport(handler),
    )
    raw, usage = provider.generate_answers(items=[make_item()], feedback={})
    assert raw == {"q1": None}
    assert usage.calls == 1

    error_provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="key",
        model="deepseek-flash",
        transport=httpx.MockTransport(lambda request: httpx.Response(500)),
    )
    error_raw, error_usage = error_provider.generate_answers(
        items=[make_item()], feedback={}
    )
    assert error_raw == {"q1": None}
    assert error_usage.calls == 1


def test_generate_answers_reports_upstream_http_status_and_timeout_reason(caplog) -> None:
    reasons: dict[str, str] = {}
    error_provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="secret-key",
        model="deepseek-flash",
        transport=httpx.MockTransport(lambda request: httpx.Response(502)),
    )

    with caplog.at_level(logging.WARNING, logger="app.usecases.answer.services.provider"):
        raw, usage = error_provider.generate_answers(
            items=[make_item()], feedback={}, failure_reasons=reasons
        )

    assert raw == {"q1": None}
    assert usage.calls == 1
    assert reasons == {"q1": "DeepSeek trả HTTP 502"}
    assert "DeepSeek trả HTTP 502" in caplog.text
    assert "secret-key" not in caplog.text
    assert "example.test" not in caplog.text

    def timeout_handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ReadTimeout("timed out")

    timeout_provider = AnswerDeepSeekProvider(
        base_url="https://example.test",
        api_key="secret-key",
        model="deepseek-flash",
        transport=httpx.MockTransport(timeout_handler),
    )
    timeout_reasons: dict[str, str] = {}
    timeout_raw, _ = timeout_provider.generate_answers(
        items=[make_item()], feedback={}, failure_reasons=timeout_reasons
    )

    assert timeout_raw == {"q1": None}
    assert timeout_reasons == {"q1": "DeepSeek lỗi kết nối/timeout (ReadTimeout)"}
