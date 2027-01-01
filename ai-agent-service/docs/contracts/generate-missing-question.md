# Contract POST /ai/generate-missing-question — 2027-01-01

## Trạng thái

Đã triển khai agent loop có kiểm soát (2026-12-25) cho luồng sinh câu hỏi thiếu và tối ưu theo kiến trúc chunk/parallel/regenerate của sinh đáp án (2027-01-01, phương án A đã duyệt): chia câu cần sinh thành chunk ≤5 slot, chạy song song worker động, mỗi vòng gọi LLM sinh câu → validate cấu trúc/metadata/placeholder-options → check trùng `template + variables` (so với `existingQuestions`, câu đã accept trong batch và câu đã accept ở chunk khác) → blind-solve theo batch nội bộ bằng LLM (không lưu đáp án) → regenerate chỉ câu lỗi/thiếu với feedback. Mỗi slot có tối đa 3 vòng regen riêng (1 lần sinh đầu + 3 regen); hết lượt thì `missing[].reason` lấy reason cụ thể cuối cùng. Fail-fast `502` có cấu trúc khi không đủ câu hợp lệ sau giới hạn vòng lặp/ngân sách/wall-clock; **không trả partial**, không lưu DB, không đổi request/response contract khi thành công. Backend gọi qua `AiAgentQuestionGenerationAdapter` cho nhánh `QuestionService.generateExamQuestions` (PLUS thiếu câu) và dùng `AiUsageService.begin/complete` (option a) với `usage` tổng hợp. Luồng moderator regenerate vẫn dùng `AIQuestionGenerationService` cũ.

## Môi trường

Python 3.14, `.venv` riêng của service (không commit, xem `.gitignore`).

```powershell
# Tạo venv bằng Python native Windows
& 'C:\Users\dnson384\AppData\Local\Programs\Python\Python314\python.exe' -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt

# Chạy test / service
.\.venv\Scripts\python.exe -m pytest -q
$env:AI_AGENT_INTERNAL_API_KEY = '<secret>'
$env:DEEPSEEK_API_KEY = '<secret>'
.\.venv\Scripts\uvicorn.exe app.main:app --host 127.0.0.1 --port 8001
```

Bắt buộc: `AI_AGENT_INTERNAL_API_KEY`, `DEEPSEEK_API_KEY`. Tùy chọn chung: `DEEPSEEK_BASE_URL` (mặc định `https://api.deepseek.com`), `DEEPSEEK_MODEL` (`deepseek-chat`). Tùy chọn cho endpoint sinh câu thiếu:

- `AI_AGENT_QUESTION_TIMEOUT_SECONDS` (mặc định `120`): read timeout **cho mỗi LLM call**; `httpx.Timeout(connect=min(5, read), read=max(1, min(120, remaining)), write=10, pool=5)`.
- `AI_AGENT_QUESTION_BATCH_TIMEOUT_SECONDS` (mặc định `285`): wall-clock guard cho một batch; không phát call mới khi `batch_remaining < AI_AGENT_QUESTION_MIN_CALL_SECONDS`.
- `AI_AGENT_QUESTION_MIN_CALL_SECONDS` (mặc định `45`): ngưỡng tối thiểu trước khi phát call sinh/blind-solve; dừng và trả `502` với reason wall-clock cho các slot chưa có câu.
- `AI_AGENT_QUESTION_MAX_REGEN_ROUNDS` (mặc định `3`): số vòng regenerate tối đa **riêng cho từng slot** (1 lần sinh đầu + 3 regen = tối đa 4 lần thử/slot).
- `AI_AGENT_QUESTION_MAX_TOTAL_LLM_CALLS` (tùy chọn, mặc định **động** `chunks * 2 * (1 + AI_AGENT_QUESTION_MAX_REGEN_ROUNDS)`): giới hạn tổng số LLM call cho một batch, tính cả call sinh câu và blind-solve; set số nguyên để override.

Legacy `AI_AGENT_TIMEOUT_SECONDS` (`30`), `AI_AGENT_MAX_REGEN_ROUNDS` (`2`), `AI_AGENT_MAX_TOTAL_LLM_CALLS` (`30`) vẫn được `Settings` đọc để tương thích nhưng endpoint này dùng bộ `AI_AGENT_QUESTION_*` ở trên. Thiếu key bắt buộc thì `create_app()/Settings.from_env()` fail-fast. Không ghi/log giá trị secret, prompt, body LLM hay header. `GET /health` không yêu cầu auth, trả `{"status": "ok"}`.

## Xác thực

Mọi route dưới `/ai` yêu cầu header `X-Internal-Api-Key` khớp `AI_AGENT_INTERNAL_API_KEY` qua so sánh hằng thời gian (`secrets.compare_digest`). Thiếu/sai trả `401 {"detail": "Unauthorized"}`, không lộ key.

## Request

`POST /ai/generate-missing-question`, `Content-Type: application/json`.

```json
{
  "requests": [
    {
      "numberOfQuestions": 2,
      "chapterId": "chapter-1",
      "chapter": "Chương 1",
      "lessonId": "lesson-1",
      "lesson": "Bài 1",
      "exerciseType": "Bài tập",
      "questionType": "Nhiều lựa chọn",
      "difficultyLevel": "Nhận biết",
      "learningOutcome": "outcome-1",
      "existingQuestions": [
        {
          "id": "q1",
          "chapterId": "chapter-1",
          "lessonId": "lesson-1",
          "exerciseType": "Bài tập",
          "difficultyLevel": "Nhận biết",
          "learningOutcomes": ["outcome-1"],
          "questionType": "Nhiều lựa chọn",
          "question": {
            "template": "Tính <math_0>",
            "variables": { "math": { "math_0": "10 \\text{ cm}" } }
          },
          "options": [
            {
              "template": "Xem <img_0>",
              "variables": { "image": { "img_0": "Sơ đồ mạch điện" } }
            }
          ]
        }
      ]
    }
  ]
}
```

Validation khớp `GenerateQuestionRequestDTO` và `QuestionDTO`/`ContentDTO`/`VariablesDTO` của backend:

- `requests`: mảng không rỗng; mỗi phần tử là một yêu cầu thiếu câu theo thứ tự.
- `numberOfQuestions`: nguyên `1..50` (số câu thực tế cần bù). Tổng số câu cả batch tối đa `50`, vượt quá trả `422`.
- `questionType`: `Nhiều lựa chọn | Đúng sai | Trả lời ngắn`; `difficultyLevel`: `Nhận biết | Thông hiểu | Vận dụng | Vận dụng cao`.
- `chapterId`, `chapter`, `lessonId`, `lesson`, `exerciseType`, `learningOutcome`: bắt buộc, không được trống hoặc chỉ khoảng trắng.
- `existingQuestions`: mặc định `[]`; các trường nội dung (`template`, `variables.math`, `variables.image`, `learningOutcomes`, `options`) cho phép `null` để tương thích dữ liệu Legacy/back-end chưa có nội dung; khi có thì kiểm tra kiểu. Không chứa presigned URL, giữ placeholder `<math_N>`/`<img_N>` và S3 object key/descriptions.
- Payload sai validation trả `422` theo lỗi Pydantic/FastAPI.

## Cơ chế chunk, song song và regenerate

- Slot được đánh id nội bộ `r<requestIndex>-q<slotIndex>`; mỗi `requests[i]` được chia thành các chunk ≤5 slot (`CHUNK_SIZE=5`), không trộn request khác nhau trong cùng chunk.
- Worker động `resolve_chunk_workers` chọn giá trị nhỏ nhất trong `(3, 5, 7, 10)` thỏa `ceil(chunks / workers) * (120 * 2 + 45) <= 285` (mỗi wave dự phòng 2 LLM call/slot/vòng + ngưỡng call tối thiểu), fallback `10`; ví dụ ≤3 chunk → `3`, 4–5 chunk → `5`, 6–7 chunk → `7`, 8–10 chunk → `10`.
- Mỗi vòng/chunk: 1 LLM call sinh câu cho các slot còn pending (`response_format=json_object`, `temperature=0.2`, `max_tokens=12288`), gate cấu trúc/metadata/placeholder/options và check trùng `template+variables`; mọi câu vượt gate được gom vào **một** LLM call blind-solve cho chunk đó. Câu không đạt (thiếu id, id trùng, JSON/schema sai, `finish_reason != "stop"`, lỗi HTTP/kết nối, trùng existing/accepted/trong cùng vòng, blind-solve `solvable=false`) nhận reason cụ thể và chỉ các slot đó tiếp tục vòng sau với feedback; câu đã đạt được loại khỏi pending ngay.
- Chấp nhận câu mới có lock toàn batch để chống trùng `template+variables` giữa các chunk chạy song song; thứ tự `questions` trả về giữ đúng thứ tự request/slot ban đầu.
- Call cap bảo vệ bằng lock; mặc định động `chunks * 2 * (1 + max_regen_rounds)` (6 chunk/3 vòng regen → 48 call). Wall-clock guard dùng chung cho cả batch; khi một call trả quá wall-clock, chunk đánh dấu hết ngân sách và hủy các future chưa chạy.
- Provider phân biệt lỗi HTTP, timeout/kết nối, JSON không hợp lệ, `finish_reason`, thiếu/trùng id, schema sai và trả reason ngắn; log chỉ metadata an toàn (status, loại lỗi, label, số item, elapsed/remaining), không log URL/body/prompt/key.
- Usage (`model/promptTokens/completionTokens/totalTokens/cacheHitTokens/llmCalls`) được cộng dồn qua mọi call/chunk, kể cả call blind-solve và call lỗi HTTP/timeout.

## Response

`200` chỉ trả khi **đủ** câu hỏi đã qua gate, kèm `usage` tổng hợp (optional) để Java ghi nhận usage một lần/batch:

```json
{
  "questions": [
    {
      "chapterId": "chapter-1",
      "lessonId": "lesson-1",
      "exerciseType": "Bài tập",
      "difficultyLevel": "Nhận biết",
      "learningOutcome": "outcome-1",
      "questionType": "Nhiều lựa chọn",
      "question": { "template": "...", "variables": { "math": {}, "image": {} } },
      "options": []
    }
  ],
  "usage": {
    "model": "deepseek-chat",
    "promptTokens": 120,
    "completionTokens": 80,
    "totalTokens": 200,
    "cacheHitTokens": 0,
    "llmCalls": 3
  }
}
```

Lỗi nghiệp vụ/generation fail-fast: `502` với `detail` có cấu trúc. Không trả partial questions để lưu. Mỗi request còn thiếu câu tạo một entry `missing` gồm metadata định danh, `missing` = số slot còn thiếu và `reason` là tối đa 3 reason cụ thể khác nhau (nối bằng `; `), fallback `Chưa có câu hỏi hợp lệ` / thông báo chung:

```json
{
  "detail": {
    "message": "Không thể sinh đủ câu hỏi hợp lệ sau số vòng lặp cho phép",
    "missing": [
      {
        "chapterId": "chapter-1",
        "lessonId": "lesson-1",
        "questionType": "Nhiều lựa chọn",
        "difficultyLevel": "Nhận biết",
        "learningOutcome": "outcome-1",
        "missing": 1,
        "reason": "AI không xác nhận được câu hỏi có thể giải được; ..."
      }
    ]
  }
}
```

Reason phản ánh nguyên nhân cuối cùng của slot: wall-clock (`Hết ngân sách wall-clock của batch`), hết call cap (`Vượt giới hạn số lần gọi LLM cho batch`), lỗi upstream (`DeepSeek trả HTTP <status>`, `DeepSeek lỗi kết nối/timeout (<loại>)`, `DeepSeek trả dữ liệu JSON không hợp lệ`), `finish_reason`, thiếu/trùng id, schema sai, trùng `template+variables` hoặc blind-solve không giải được/không đủ dữ kiện. `usage` không có trong body `502`.

## Chuỗi timeout

| Lớp | Giá trị |
| --- | --- |
| Next.js route (`app/api/exam/generate/[draftId]/route.ts`) | `maxDuration = 360` |
| BFF Axios (`ExamsRepositoryImpl.generateExam`) | `350000` ms |
| Java `ai.agent.timeout-seconds` | `300`s read (connect `5`s), mặc định `AiAgentProperties` và `application.yml` |
| Agent wall-clock guard | `285`s (`AI_AGENT_QUESTION_BATCH_TIMEOUT_SECONDS`) |
| Agent ngưỡng dừng trước khi gọi LLM | `45`s (`AI_AGENT_QUESTION_MIN_CALL_SECONDS`) |
| Agent read timeout cho mỗi LLM call | `120`s (`AI_AGENT_QUESTION_TIMEOUT_SECONDS`) |

`ai.agent.answer-timeout-seconds` (300s) vẫn dùng riêng cho `/ai/generate-answers`; backend adapter câu hỏi dùng `ai.agent.timeout-seconds`. Legacy `AI_AGENT_TIMEOUT_SECONDS=30` vẫn áp dụng cho chấm trả lời ngắn/nhánh dùng provider cũ, không còn dùng cho `/ai/generate-missing-question`.

## Symbols

| Thành phần | Vai trò |
| --- | --- |
| [app/main.py](../../app/main.py) | `create_app`, `GET /health` |
| [app/config/settings.py](../../app/config/settings.py) | `Settings.from_env`, các field/env `question_*`, legacy `timeout_seconds`/`max_regen_rounds`/`max_total_llm_calls_per_batch` |
| [app/api/dependencies/auth.py](../../app/api/dependencies/auth.py) | `require_internal_api_key`, `INTERNAL_API_KEY_HEADER` |
| [app/api/routes/ai.py](../../app/api/routes/ai.py) | `create_ai_router`, `POST /ai/generate-missing-question`, wire `question_timeout_seconds`/`question_*` |
| [app/api/schemas/generate_missing_question.py](../../app/api/schemas/generate_missing_question.py) | Re-export schema API |
| [app/usecases/generation/dto/generate_missing_question.py](../../app/usecases/generation/dto/generate_missing_question.py) | Canonical Pydantic DTOs |
| [app/usecases/generation/generate_missing_question.py](../../app/usecases/generation/generate_missing_question.py) | `GenerateMissingQuestionUsecase.execute`, `_run_chunk`, `resolve_chunk_workers`, chunking/parallel/regen/guards và lỗi `502` có cấu trúc |
| [app/usecases/generation/services/provider.py](../../app/usecases/generation/services/provider.py) | `DeepSeekProvider.generate_chunk`, `solve_candidates`, `_call_chat`, `QuestionBatchTimeout`, `MAX_TOKENS=12288` |
| [app/usecases/generation/services/llm.py](../../app/usecases/generation/services/llm.py) | `LLMProvider` protocol (`generate_chunk`/`solve_candidates`), `LLMUsage` |
| [app/usecases/generation/services/state.py](../../app/usecases/generation/services/state.py) | `QuestionChunk`, `ChunkResult` |
| [app/usecases/generation/services/policy.py](../../app/usecases/generation/services/policy.py) | `AgentPolicy.validate_batch_size` (tổng ≤50) |
| [app/usecases/generation/services/validation.py](../../app/usecases/generation/services/validation.py) | `validate_candidate`, `question_signature` |
| [app/usecases/generation/services/normalization.py](../../app/usecases/generation/services/normalization.py) | `canonical_question_key` |
| [AiAgentQuestionGenerationAdapter.java](../../../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentQuestionGenerationAdapter.java) | Gọi HTTP agent (connect 5s/read `timeout-seconds`), log lỗi an toàn qua `AiAgentErrorBodyFormatter`, ném `AIGenerationException` chung |
| [AiAgentErrorBodyFormatter.java](../../../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentErrorBodyFormatter.java) | Format an toàn `detail.message` + tối đa 5 `missing[].reason` (≤200 ký tự/reason), metadata cho body HTML/rỗng, dùng chung với adapter sinh đáp án |
| [AiAgentProperties.java](../../../backend/src/main/java/com/wedu/exam_creation/ai/properties/AiAgentProperties.java), [application.yml](../../../backend/src/main/resources/application.yml) | `ai.agent.timeout-seconds` mặc định `300` |
| [ExamsRepositoryImpl.ts](../../../frontend/infrastructure/repositories/ExamsRepositoryImpl.ts), [route.ts](<../../../frontend/app/api/exam/generate/[draftId]/route.ts>) | BFF Axios `timeout: 350000`, Next `maxDuration = 360` |

## Validation đã chạy

2027-01-01 (chunk/parallel/regenerate + timeout chain):

- `ai-agent-service`: `.\.venv\Scripts\python.exe -m pytest -q` → **71 passed**, 1 warning deprecation Starlette/httpx từ TestClient. Gồm test usecase (chunk 5, giữ thứ tự request/slot, worker động, regen riêng slot, reason cụ thể cuối cùng, trùng trong/cross-chunk có lock, call cap động, wall-clock/min-call, provider timeout, usage, cấu hình mặc định/env) và test provider mới (`generate_chunk`/`solve_candidates`, timeout cap theo remaining, `finish_reason`, JSON/HTTP lỗi, log an toàn, map id/trùng/thiếu/invalid).
- Backend: `.\mvnw.cmd spotless:apply` và `.\mvnw.cmd -q spotless:check` đạt. Targeted `.\mvnw.cmd test "-Dtest=AiAgentQuestionGenerationAdapterTest,AiAgentAnswerGenerationAdapterTest,AiAgentErrorBodyFormatterTest"` đạt. Full `.\mvnw.cmd -q test` → **1694 tests, 0 failures/errors/skipped** (145 report files). `AiAgentQuestionGenerationAdapterTest` (8 ca) và `AiAgentErrorBodyFormatterTest` (5 ca) mới; answer adapter chuyển sang formatter dùng chung vẫn đạt test hiện có.
- Frontend: Prettier `--check` hai file sửa đạt; `npx eslint .` đạt (exit 0); `npm run build` đạt.
- Chưa smoke end-to-end Java↔FastAPI, chưa gọi DeepSeek/LLM thật, chưa chạy với MongoDB/Telegram thật.

2026-12-25 (agent loop): `.\.venv\Scripts\python.exe -m pytest -q` → 8 passed, 1 warning Starlette/httpx deprecation từ TestClient. Chưa test LLM/provider thật, chưa smoke end-to-end Java↔FastAPI.

2026-12-24 (scaffold): `.\.venv\Scripts\python.exe -m pytest -q` → 19 passed (1 warning). Smoke test uvicorn: `/health` 200, endpoint có key 200 `{"questions": []}`, không key 401.
