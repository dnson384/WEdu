# Contract POST /ai/generate-answers — 2026-12-30

## Trạng thái

Đã triển khai (2026-12-28, cập nhật 2026-12-29 và 2026-12-30 theo phương án B2) cho luồng nộp bài → backend collect câu hỏi → gọi một batch tới `ai-agent-service` → chia chunk ≤5 câu, mỗi chunk 1 agent loop (sinh → verify → **mỗi câu còn lỗi/thiếu có 3 vòng regenerate riêng**, 1 LLM call/vòng cho các câu còn pending của chunk) chạy song song → trả `200` với `answers` (tập con theo thứ tự request) + `missing[{id, reason}]` + `usage` tổng hợp → backend lưu từng đáp án hợp lệ chờ duyệt (`PENDING_REVIEW`), đánh dấu câu thiếu để retry chỉ các câu đó. Giữ nguyên `/ai/generate-missing-question`.

## Môi trường

Python 3.14, `.venv` riêng (xem [generate-missing-question.md](generate-missing-question.md)). Bắt buộc `AI_AGENT_INTERNAL_API_KEY`, `DEEPSEEK_API_KEY`. Tùy chọn bổ sung cho endpoint này:

- `AI_AGENT_ANSWER_TIMEOUT_SECONDS` (mặc định `120`): timeout read **cho mỗi LLM call**; `httpx.Timeout(connect=5, read=max(1, min(120, remaining)), write=10, pool=5)` (không còn trần cộng dồn 120s cho cả chunk 3 vòng).
- `AI_AGENT_ANSWER_BATCH_TIMEOUT_SECONDS` (mặc định `285`): wall-clock guard cho 1 batch, dừng phát call mới trước khi HTTP client Java cắt (`answer-timeout-seconds: 300`); trả `200` kèm `missing` với reason `Hết ngân sách wall-clock của batch` cho các câu chưa có đáp án.
- `AI_AGENT_ANSWER_MIN_CALL_SECONDS` (mặc định `45`): không phát LLM call nếu `batch_remaining < 45s`, để tránh cắt ngang request giữa chừng.
- `AI_AGENT_ANSWER_MAX_REGEN_ROUNDS` (mặc định `3`): số vòng regenerate tối đa **riêng cho từng câu** (1 lần sinh đầu + 3 regen = tối đa 4 lần thử/câu); tách riêng khỏi `AI_AGENT_QUESTION_MAX_REGEN_ROUNDS` (cũng mặc định `3`) của `/ai/generate-missing-question` và legacy `AI_AGENT_MAX_REGEN_ROUNDS`.
- `AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS` (tùy chọn, mặc định **động** `ceil(len(requests) / 5) * (1 + AI_AGENT_ANSWER_MAX_REGEN_ROUNDS)`): giới hạn tổng số LLM call cho 1 batch; với đề 28 câu (6 chunk) và 3 vòng regenerate → 24 call, trần 100 lệnh hỏi (~70 câu, 14 chunk) → 56 call. Set env số nguyên để override; xóa/tăng nếu env deploy còn giá trị cũ `30`.
- Không còn `AI_AGENT_ANSWER_MAX_WORKERS`: số worker chunk được chọn động nhỏ nhất trong `(3, 5, 7, 10)` sao cho `ceil(chunk_count / workers) * (120 + 60) <= 285` giây (`resolve_chunk_workers`, 60s dự phòng regenerate); với 6 chunk → 7 worker (1 wave), ưu tiên nhẹ tải.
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

- `requests`: `min_length=1` (không còn trần 50 item; trần 100 **lệnh hỏi** của tổng đề được chặn ở FE/BE trước khi gọi API); `id` không trống và duy nhất trong batch; `type`: `Nhiều lựa chọn | Đúng sai | Trả lời ngắn`.
- `question`, `options`: khớp `ContentDTO`/`VariablesDTO` của backend, giữ `<math_N>`/`<img_N>` và S3 key; không chứa presigned URL; placeholder phải khớp đúng `variables.math`/`variables.image`. `Nhiều lựa chọn`/`Đúng sai` có 4 option, `Trả lời ngắn` không có option.
- `imageDataUrls`: map `S3 key → data:image/(jpeg|png|webp|gif);base64,...`; key phải là stored key (`media/...`) có trong snapshot của câu đó; tối đa 12 ảnh và ≤24 MiB tổng độ dài chuỗi/câu.
- Payload sai validation trả `422` (Pydantic/FastAPI hoặc `{"detail": {"id": ..., "message": ...}}` / `{"detail": "id phải là duy nhất trong batch"}`).

## Response

`200` với `answers` (đầy đủ hoặc một phần), `missing` (rỗng khi đủ đáp án) và `usage` tổng hợp:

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
  "missing": [
    { "id": "q2", "reason": "Hết ngân sách wall-clock của batch" }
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

`answers` là mảng phẳng theo đúng thứ tự `requests` (chỉ chứa item có đáp án hợp lệ), `missing` liệt kê đúng các `id` còn thiếu kèm `reason` ngắn theo thứ tự `requests`, `usage` là tổng hợp trên mọi chunk/vòng. Không tự retry kết quả mơ hồ; lỗi transport/crash bất ngờ ở cấp HTTP/Java vẫn fail-all và trả thông báo chung.

Gate đầu ra (khớp `PracticeRules.validateGeneratedAnswer` + `AnswerContentService` của backend):
- Mỗi chunk ≤5 câu gửi **1 LLM request** trả `{"answers": [{"id", "answer"}, ...]}` đủ id của chunk; `response_format=json_object`, `temperature=0`, `max_tokens=12288`, `choices[0].finish_reason == "stop"` (từ chối `"length"`/`"content_filter"` thay vì parse JSON cắt ngang). Provider tách `answer` theo `id`; `parse_answer_candidate` validate trực tiếp payload `answer` đó (không bóc thêm lớp `{"answer": ...}`).
- `answer.content.template/variables` hợp lệ, placeholder `<math_N>`/`<img_N>` khớp đúng biến, ảnh chỉ tái dùng S3 key thuộc snapshot, không tạo URL/key mới.
- Metadata đúng loại: `Nhiều lựa chọn` → `choice` trong `0..3`; `Đúng sai` → `statements` đủ 4 boolean; `Trả lời ngắn` → `numericValue` + `tolerance >= 0` hoặc `accepted` không rỗng, không có `choice`/`statements`.
- `{"unanswerable": true}` hoặc JSON/field sai → chỉ regenerate các câu lỗi/thiếu còn pending trong chính chunk đó; mỗi câu có bộ đếm riêng `AI_AGENT_ANSWER_MAX_REGEN_ROUNDS` (3) vòng, câu hợp lệ được loại khỏi pending ngay và câu khác không bị ảnh hưởng khi một câu hết lượt; ngân sách call động `ceil(len(requests)/5) * (1 + max_regen_rounds)` (hoặc override `AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS`), wall-clock `AI_AGENT_ANSWER_BATCH_TIMEOUT_SECONDS` (285s), timeout **mỗi LLM call** `AI_AGENT_ANSWER_TIMEOUT_SECONDS` (120s), dừng trước khi gọi nếu `batch_remaining < AI_AGENT_ANSWER_MIN_CALL_SECONDS` (45s).

`reason` trong `missing` phân biệt ngân sách (`Hết ngân sách wall-clock của batch`, `Vượt giới hạn số lần gọi LLM cho batch`), lỗi upstream (`DeepSeek trả HTTP <status>`, `DeepSeek lỗi kết nối/timeout (<loại>)`, `DeepSeek trả dữ liệu JSON không hợp lệ`), lỗi output/validate (`AI chưa dừng bình thường (finish_reason=...)`, `AI không đủ dữ kiện để giải; cần moderator nhập đáp án`, reason validate cụ thể như `content has malformed placeholder`). Khi một câu hết `AI_AGENT_ANSWER_MAX_REGEN_ROUNDS` vòng, `reason` là **reason cụ thể cuối cùng** của câu đó; chỉ fallback `Không thể sinh đủ đáp án hợp lệ sau số vòng lặp cho phép` nếu không có reason. Provider chỉ log status/loại lỗi + `elapsed`/`remaining`, không log URL/body/key; usecase log `batch_elapsed`/`chunk_elapsed`/`batch_remaining`; backend log tối đa 200 ký tự mỗi reason, không log body HTML từ proxy hay `imageDataUrls`/header, và không đưa `reason` vào message trả người dùng. Agent trả `502` cho lỗi xác thực `401`/payload `422` hoặc crash không xử lý được; backend vẫn xử lý timeout/5xx/connect như fail-all an toàn (`AI_TIMEOUT`/`AI_REJECTED`/`AI_UNAVAILABLE`). Thông báo trả người dùng cho partial vẫn chung (`ANSWER_GENERATION_INCOMPLETE`/503).

## Chuỗi timeout

| Lớp | Giá trị |
| --- | --- |
| Browser / Next.js | 360s / 360s |
| BFF Axios (`PracticeRepositoryImpl`) | 350000 ms |
| Java `REQUEST_NANOS` | 340s |
| Java `ai.agent.answer-timeout-seconds` | 300s (connect 5s) |
| Agent wall-clock guard | 285s |
| Agent ngưỡng dừng trước khi gọi LLM | 45s (`AI_AGENT_ANSWER_MIN_CALL_SECONDS`) |
| Agent read timeout cho mỗi LLM call | 120s (`AI_AGENT_ANSWER_TIMEOUT_SECONDS`) |
| `claimAnswer` lease | 360s |
| `AI_AGENT_TIMEOUT_SECONDS` (legacy) | 30s giữ cho chấm trả lời ngắn; `/ai/generate-missing-question` đã dùng chuỗi timeout riêng (`AI_AGENT_QUESTION_*`, xem [contract sinh câu thiếu](generate-missing-question.md#chuỗi-timeout)) |

## Symbols

| Thành phần | Vai trò |
| --- | --- |
| [app/main.py](../../app/main.py) | `create_app`, `answer_provider` DI, `GET /health` |
| [app/config/settings.py](../../app/config/settings.py) | `Settings.from_env`, cấu hình answer batch |
| [app/api/routes/ai.py](../../app/api/routes/ai.py) | `create_ai_router`, `POST /ai/generate-answers` |
| [app/api/schemas/generate_answers.py](../../app/api/schemas/generate_answers.py) | Re-export schema API |
| [app/usecases/answer/dto/generate_answers.py](../../app/usecases/answer/dto/generate_answers.py) | Pydantic DTO request/response |
| [app/usecases/answer/generate_answers.py](../../app/usecases/answer/generate_answers.py) | `GenerateAnswersUsecase.execute`, `resolve_chunk_workers` |
| [app/usecases/answer/services/provider.py](../../app/usecases/answer/services/provider.py) | `AnswerDeepSeekProvider.generate_chunk`, `AnswerBatchTimeout` |
| [app/usecases/answer/services/validation.py](../../app/usecases/answer/services/validation.py) | `validate_request_item`, `validate_answer`, `parse_answer_candidate` |
| [app/usecases/generation/services/llm.py](../../app/usecases/generation/services/llm.py) | `LLMUsage.merge`, `extract_json_object` |

## Validation đã chạy

2026-12-30: `.\.venv\Scripts\python.exe -m pytest -q` → 46 passed, 1 warning Starlette/httpx deprecation từ TestClient (gồm regression test provider thật → usecase cho 2 chunk 5+2, test 3 vòng regen/câu, reason cụ thể cuối cùng và câu lỗi không chặn câu hợp lệ cùng chunk). Chưa test LLM/S3 thật, chưa smoke end-to-end Java↔FastAPI.
