# Contract POST /ai/generate-missing-question — 2026-12-24

## Trạng thái

Đã triển khai agent loop có kiểm soát (2026-12-25) cho luồng sinh câu hỏi thiếu: generate → validate cấu trúc/metadata/placeholder-options → check trùng `template + variables` (so với `existingQuestions` và câu mới đã accept trong batch) → blind-solve nội bộ bằng LLM (không lưu đáp án) → regenerate chỉ câu lỗi/thiếu. Fail-fast `502` có cấu trúc khi không đủ câu hợp lệ sau giới hạn vòng lặp/budget call; không trả partial, không lưu DB. Backend đã nối qua `AiAgentQuestionGenerationAdapter` cho nhánh `QuestionService.generateExamQuestions` (PLUS thiếu câu) và dùng `AiUsageService.begin/complete` (option a) với `usage` tổng hợp. Luồng moderator regenerate vẫn dùng `AIQuestionGenerationService` cũ.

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

Bắt buộc: `AI_AGENT_INTERNAL_API_KEY`, `DEEPSEEK_API_KEY`. Tùy chọn: `DEEPSEEK_BASE_URL` (mặc định `https://api.deepseek.com`), `DEEPSEEK_MODEL` (`deepseek-chat`), `AI_AGENT_TIMEOUT_SECONDS` (`30`), `AI_AGENT_MAX_REGEN_ROUNDS` (`2`), `AI_AGENT_MAX_TOTAL_LLM_CALLS` (`30`). Thiếu key bắt buộc thì `create_app()/Settings.from_env()` fail-fast. Không ghi/log giá trị secret. `GET /health` không yêu cầu auth, trả `{"status": "ok"}`.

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
- `numberOfQuestions`: nguyên `1..50` (số câu thực tế cần bù).
- `questionType`: `Nhiều lựa chọn | Đúng sai | Trả lời ngắn`; `difficultyLevel`: `Nhận biết | Thông hiểu | Vận dụng | Vận dụng cao`.
- `chapterId`, `chapter`, `lessonId`, `lesson`, `exerciseType`, `learningOutcome`: bắt buộc, không được trống hoặc chỉ khoảng trắng.
- `existingQuestions`: mặc định `[]`; các trường nội dung (`template`, `variables.math`, `variables.image`, `learningOutcomes`, `options`) cho phép `null` để tương thích dữ liệu Legacy/back-end chưa có nội dung; khi có thì kiểm tra kiểu. Không chứa presigned URL, giữ placeholder `<math_N>`/`<img_N>` và S3 object key/descriptions.
- Payload sai validation trả `422` theo lỗi Pydantic/FastAPI.

## Response

`200` trả câu hỏi đã qua gate và `usage` tổng hợp (optional) để Java ghi nhận usage một lần/batch:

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

Lỗi nghiệp vụ/generation fail-fast: `502` với detail có cấu trúc (ví dụ thiếu câu sau max rounds/budget). Không trả partial questions để lưu.

## Symbols

| Thành phần | Vai trò |
| --- | --- |
| [app/main.py](../../app/main.py) | `create_app`, `app`, `GET /health` |
| [app/config/settings.py](../../app/config/settings.py) | `Settings.from_env`, `INTERNAL_API_KEY_ENV` |
| [app/api/dependencies/auth.py](../../app/api/dependencies/auth.py) | `require_internal_api_key`, `INTERNAL_API_KEY_HEADER` |
| [app/api/routes/ai.py](../../app/api/routes/ai.py) | `create_ai_router`, `POST /ai/generate-missing-question` |
| [app/api/schemas/generate_missing_question.py](../../app/api/schemas/generate_missing_question.py) | Re-export schema API |
| [app/usecases/generation/dto/generate_missing_question.py](../../app/usecases/generation/dto/generate_missing_question.py) | Canonical Pydantic DTOs |
| [app/usecases/generation/generate_missing_question.py](../../app/usecases/generation/generate_missing_question.py) | `GenerateMissingQuestionUsecase.execute` (stub) |

## Validation đã chạy

2026-12-25 (agent loop): `.\.venv\Scripts\python.exe -m pytest -q` → 8 passed, 1 warning Starlette/httpx deprecation từ TestClient. Chưa test LLM/provider thật, chưa smoke end-to-end Java↔FastAPI.

2026-12-24 (scaffold): `.\.venv\Scripts\python.exe -m pytest -q` → 19 passed (1 warning). Smoke test uvicorn: `/health` 200, endpoint có key 200 `{"questions": []}`, không key 401.
