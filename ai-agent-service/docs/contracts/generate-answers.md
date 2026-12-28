# Contract POST /ai/generate-answers — 2026-12-28

## Trạng thái

Đã triển khai (2026-12-28) cho luồng nộp bài → backend collect câu hỏi → gọi một batch tới `ai-agent-service` → sinh/kiểm tra/sinh lại đáp án có kiểm soát → trả danh sách đáp án khớp theo `id` kèm `usage` tổng hợp → backend lưu chờ duyệt (`PENDING_REVIEW`). Giữ nguyên `/ai/generate-missing-question`.

## Môi trường

Python 3.14, `.venv` riêng (xem [generate-missing-question.md](generate-missing-question.md)). Bắt buộc `AI_AGENT_INTERNAL_API_KEY`, `DEEPSEEK_API_KEY`. Tùy chọn bổ sung cho endpoint này:

- `AI_AGENT_ANSWER_BATCH_TIMEOUT_SECONDS` (mặc định `90`): wall-clock guard cho 1 batch, kết thúc bằng `502` trước khi HTTP client Java cắt.
- `AI_AGENT_ANSWER_MAX_WORKERS` (mặc định `4`): số luồng gọi LLM song song trong 1 batch.
- `AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS` (tùy chọn, mặc định **động** `len(requests) * (1 + AI_AGENT_MAX_REGEN_ROUNDS)`): giới hạn tổng số LLM call cho 1 batch; với đề 28 câu và 2 vòng regenerate → 84 call, trần contract 50 item → 150 call. Set env số nguyên để override khi cần; lưu ý nếu env deploy còn giá trị cũ `30` sẽ vẫn giới hạn 30 call.
- `DEEPSEEK_MODEL` nên khớp `ai.deepseek.model` của backend (`deepseek-flash`) để bảng giá `AiUsageService` khớp model thực tế.

Không cấp AWS credential cho service này; Java đọc S3 và gửi `imageDataUrls` (tối đa 12 ảnh/câu, ≤24 MiB tổng chuỗi data URL/câu). Không ghi/log secret hay data URL. `GET /health` không yêu cầu auth.

## Xác thực

Mọi route dưới `/ai` yêu cầu `X-Internal-Api-Key` khớp `AI_AGENT_INTERNAL_API_KEY` (`secrets.compare_digest`). Thiếu/sai trả `401 {"detail": "Unauthorized"}`.

## Request

`POST /ai/generate-answers`, `Content-Type: application/json`.

```json
{
  "requests": [
    {
      "id": "q1",
      "type": "Nhiều lựa chọn",
      "version": "1",
      "question": {
        "template": "Xem <img_0> và tính <math_0>",
        "variables": { "math": { "math_0": "F" }, "image": { "img_0": "media/a.png" } }
      },
      "options": [
        { "template": "PA 0", "variables": { "math": {}, "image": {} } },
        { "template": "PA 1", "variables": { "math": {}, "image": {} } },
        { "template": "PA 2", "variables": { "math": {}, "image": {} } },
        { "template": "PA 3", "variables": { "math": {}, "image": {} } }
      ],
      "imageDataUrls": { "media/a.png": "data:image/png;base64,..." }
    }
  ]
}
```

Validation:

- `requests`: `1..50` item; `id` không trống và duy nhất trong batch; `type`: `Nhiều lựa chọn | Đúng sai | Trả lời ngắn`.
- `question`, `options`: khớp `ContentDTO`/`VariablesDTO` của backend, giữ `<math_N>`/`<img_N>` và S3 key; không chứa presigned URL; placeholder phải khớp đúng `variables.math`/`variables.image`. `Nhiều lựa chọn`/`Đúng sai` có 4 option, `Trả lời ngắn` không có option.
- `imageDataUrls`: map `S3 key → data:image/(jpeg|png|webp|gif);base64,...`; key phải là stored key (`media/...`) có trong snapshot của câu đó; tối đa 12 ảnh và ≤24 MiB tổng độ dài chuỗi/câu.
- Payload sai validation trả `422` (Pydantic/FastAPI hoặc `{"detail": {"id": ..., "message": ...}}` / `{"detail": "id phải là duy nhất trong batch"}`).

## Response

`200` chỉ khi **mọi** item có đáp án hợp lệ:

```json
{
  "answers": [
    {
      "id": "q1",
      "answer": {
        "choice": 1,
        "statements": null,
        "accepted": null,
        "numericValue": null,
        "tolerance": null,
        "unit": null,
        "content": {
          "template": "Lời giải <math_0>",
          "variables": { "math": { "math_0": "F=ma" }, "image": {} }
        }
      }
    }
  ],
  "usage": {
    "model": "deepseek-flash",
    "promptTokens": 120,
    "completionTokens": 80,
    "totalTokens": 200,
    "cacheHitTokens": 0,
    "llmCalls": 3
  }
}
```

Gate đầu ra (khớp `PracticeRules.validateGeneratedAnswer` + `AnswerContentService` của backend):
- `choices[0].finish_reason == "stop"` (từ chối `"length"`/`"content_filter"` thay vì parse JSON cắt ngang); `response_format=json_object`, `temperature=0`, `max_tokens=6144`.
- `answer.content.template/variables` hợp lệ, placeholder `<math_N>`/`<img_N>` khớp đúng biến, ảnh chỉ tái dùng S3 key thuộc snapshot, không tạo URL/key mới.
- Metadata đúng loại: `Nhiều lựa chọn` → `choice` trong `0..3`; `Đúng sai` → `statements` đủ 4 boolean; `Trả lời ngắn` → `numericValue` + `tolerance >= 0` hoặc `accepted` không rỗng, không có `choice`/`statements`.
- `{"unanswerable": true}` hoặc JSON/field sai → đưa vào vòng regenerate có feedback; chỉ regenerate item lỗi/thiếu; tối đa `AI_AGENT_MAX_REGEN_ROUNDS` (2), ngân sách call động `len(requests) * (1 + max_regen_rounds)` (hoặc override `AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS`) và wall-clock `AI_AGENT_ANSWER_BATCH_TIMEOUT_SECONDS` (90s).

Lỗi fail-fast: `502` với `{"detail": {"message": "...", "missing": [{"id": "...", "reason": "..."}]}}`; **không trả partial**, backend đánh dấu toàn bộ câu đã claim của batch là `FAILED`/`UNKNOWN` để retry. `reason` phân biệt lỗi upstream (`DeepSeek trả HTTP <status>`, `DeepSeek lỗi kết nối/timeout (<loại>)`, `DeepSeek trả dữ liệu JSON không hợp lệ`) với lỗi output (`AI chưa dừng bình thường (finish_reason=...)`, validate/JSON sai). Provider chỉ log status/loại lỗi, không log URL/body/key; Java adapter log `detail.message` + tối đa 5 `missing[].reason` (mỗi reason tối đa 200 ký tự), không log body HTML từ proxy hay `imageDataUrls`/header. Thông báo trả người dùng vẫn chung (`AI_REJECTED`/503).

## Symbols

| Thành phần | Vai trò |
| --- | --- |
| [app/main.py](../../app/main.py) | `create_app`, `answer_provider` DI, `GET /health` |
| [app/config/settings.py](../../app/config/settings.py) | `Settings.from_env`, cấu hình answer batch |
| [app/api/routes/ai.py](../../app/api/routes/ai.py) | `create_ai_router`, `POST /ai/generate-answers` |
| [app/api/schemas/generate_answers.py](../../app/api/schemas/generate_answers.py) | Re-export schema API |
| [app/usecases/answer/dto/generate_answers.py](../../app/usecases/answer/dto/generate_answers.py) | Pydantic DTO request/response |
| [app/usecases/answer/generate_answers.py](../../app/usecases/answer/generate_answers.py) | `GenerateAnswersUsecase.execute` |
| [app/usecases/answer/services/provider.py](../../app/usecases/answer/services/provider.py) | `AnswerDeepSeekProvider`, `AnswerBatchTimeout` |
| [app/usecases/answer/services/validation.py](../../app/usecases/answer/services/validation.py) | `validate_request_item`, `validate_answer`, `parse_answer_candidate` |
| [app/usecases/generation/services/llm.py](../../app/usecases/generation/services/llm.py) | `LLMUsage.merge`, `extract_json_object` |

## Validation đã chạy

2026-12-28 (cập nhật call động + chẩn đoán 502): `.\.venv\Scripts\python.exe -m pytest -q` → 30 passed, 1 warning Starlette/httpx deprecation từ TestClient; backend `.\mvnw.cmd -q test` → 1671 tests, 0 failures/errors/skipped. Chưa test LLM/S3 thật, chưa smoke end-to-end Java↔FastAPI.
