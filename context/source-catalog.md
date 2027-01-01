# Source catalogue WEdu

## Sinh câu hỏi thiếu chunk/parallel/regenerate — 2027-01-01

| File | Symbol / nội dung |
| --- | --- |
| [app/config/settings.py](../ai-agent-service/app/config/settings.py) | Thêm env/field `question_timeout_seconds=120`, `question_batch_timeout_seconds=285`, `question_min_call_seconds=45`, `question_max_regen_rounds=3`, `question_max_total_llm_calls=None` (`AI_AGENT_QUESTION_*`); giữ legacy `timeout_seconds`/`max_regen_rounds`/`max_total_llm_calls_per_batch` cho tương thích. |
| [app/api/routes/ai.py](../ai-agent-service/app/api/routes/ai.py) | Wire `DeepSeekProvider(..., timeout_seconds=settings.question_timeout_seconds)` và `GenerateMissingQuestionUsecase(max_regen_rounds=settings.question_max_regen_rounds, max_total_llm_calls=settings.question_max_total_llm_calls, wall_timeout_seconds=settings.question_batch_timeout_seconds, min_call_seconds=settings.question_min_call_seconds)`. |
| [app/usecases/generation/generate_missing_question.py](../ai-agent-service/app/usecases/generation/generate_missing_question.py) | `resolve_chunk_workers` `(3, 5, 7, 10)`, `CHUNK_SIZE=5`, `_run_chunk` regen riêng slot 3 vòng, reason cụ thể cuối cùng, blind-solve gom chunk, lock `global_accepted_keys` chống trùng cross-chunk, call cap động `chunks * 2 * (1 + max_regen_rounds)`, wall guard 285s/min-call 45s, trả `questions + usage` hoặc `502 detail.message/missing[]`. |
| [app/usecases/generation/services/provider.py](../ai-agent-service/app/usecases/generation/services/provider.py) | `DeepSeekProvider.generate_chunk`, `solve_candidates`, `_call_chat`, `QuestionBatchTimeout`, `MAX_TOKENS=12288`, `temperature=0.2`, timeout cap `max(1, min(120, remaining_seconds))`, `response_format=json_object`; reason JSON/HTTP/timeout/`finish_reason`/id/thiếu/trùng/invalid; log an toàn metadata. |
| [app/usecases/generation/services/llm.py](../ai-agent-service/app/usecases/generation/services/llm.py) | `LLMProvider` protocol đổi sang `generate_chunk`/`solve_candidates`; `LLMUsage` dùng chung, `add`/`merge` cộng usage kể cả call lỗi. |
| [app/usecases/generation/services/state.py](../ai-agent-service/app/usecases/generation/services/state.py) | `QuestionChunk(item, slot_ids)`, `ChunkResult(usage, accepted, feedback, failure_reasons)`. |
| [app/usecases/generation/services/policy.py](../ai-agent-service/app/usecases/generation/services/policy.py) | Giữ `AgentPolicy.validate_batch_size` (tổng ≤50); bỏ giới hạn/khái niệm cũ không còn dùng. |
| [tests/conftest.py](../ai-agent-service/tests/conftest.py), [test_generate_missing_question.py](../ai-agent-service/tests/unit/usecases/test_generate_missing_question.py), [test_generate_question_provider.py](../ai-agent-service/tests/unit/usecases/test_generate_question_provider.py), [test_ai_routes.py](../ai-agent-service/tests/integration/test_ai_routes.py) | `FakeProvider` dùng `generate_chunk`/`solve_candidates`; 18 ca usecase (chunk/order/worker/regen/cross-chunk/reason/cap/wall/env) + 9 ca provider (prompt/timeout cap/finish_reason/JSON/HTTP/log/map id/blind-solve) + route 200/502/401/422. |
| [ai/usecase/AiAgentQuestionGenerationAdapter.java](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentQuestionGenerationAdapter.java) | Connect timeout `5000ms`, read `timeout-seconds`; bắt `RestClientResponseException`/`ResourceAccessException`, log an toàn qua `AiAgentErrorBodyFormatter`, giữ `AIGenerationException` chung. |
| [ai/usecase/AiAgentErrorBodyFormatter.java](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentErrorBodyFormatter.java), [AiAgentAnswerGenerationAdapter.java](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentAnswerGenerationAdapter.java) | Tách formatter lỗi HTTP an toàn dùng chung (status/content-type, `detail.message`, tối đa 5 `missing[].reason`, cắt 200 ký tự, metadata body HTML/rỗng); answer adapter hành vi giữ nguyên. |
| [ai/properties/AiAgentProperties.java](../backend/src/main/java/com/wedu/exam_creation/ai/properties/AiAgentProperties.java), [application.yml](../backend/src/main/resources/application.yml) | `ai.agent.timeout-seconds` mặc định `120 → 300`; `answer-timeout-seconds` giữ `300`. |
| [AiAgentQuestionGenerationAdapterTest.java](../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AiAgentQuestionGenerationAdapterTest.java), [AiAgentErrorBodyFormatterTest.java](../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AiAgentErrorBodyFormatterTest.java) | 8 ca adapter (200, 502 JSON/HTML/timeout an toàn, thiếu config, requests rỗng, response thiếu questions) + 5 ca formatter (structured, text detail, HTML, body rỗng, JSON không summary). |
| [ExamsRepositoryImpl.ts](../frontend/infrastructure/repositories/ExamsRepositoryImpl.ts), [route.ts](<../frontend/app/api/exam/generate/[draftId]/route.ts>) | `generateExam` Axios `timeout: 350000`; Next route thêm `export const maxDuration = 360`. |
| [generate-missing-question.md](../ai-agent-service/docs/contracts/generate-missing-question.md), [generate-answers.md](../ai-agent-service/docs/contracts/generate-answers.md) | Cập nhật contract câu hỏi (chunk/worker/regen/guards/env/502/timeout chain/validation); sửa tham chiếu env câu hỏi trong contract đáp án. |

## Dọn `AIAnswerGenerationService.generate` — 2026-12-31

| File | Symbol / nội dung |
| --- | --- |
| [ai/usecase/AIAnswerGenerationService.java](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationService.java) | Xóa `generate(GenerateAnswerRequestDTO)` và import `GenerateAnswerRequestDTO`, `AIAnswerResponseDTO`; giữ `request(String, String, List<ContentDTO>)` cho `AIShortAnswerGradingService.grade`. |
| [ai/usecase/AIAnswerGenerationServiceTest.java](../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationServiceTest.java) | Thay `test_generate_001..009` bằng `test_request_001..008` (JSON hợp lệ, ảnh data URL, >12 ảnh, >24 MiB, JSON sai, `finish_reason=length`, timeout, lỗi ảnh S3). |
| [ai/usecase/AIQuestionGenerationService.java](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIQuestionGenerationService.java), [moderator/usecase/ReviewPendingQuestionUsecase.java](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecase.java) | Giữ nguyên: `generateQuestions` vẫn được `ReviewPendingQuestionUsecase.reject` gọi khi sinh lại câu chờ duyệt. |

## Tối ưu batch sinh đáp án: chunk 5 câu, trần 100 lệnh hỏi và partial retry (B2) — 2026-12-29 / 2026-12-30

| File | Symbol / nội dung |
| --- | --- |
| [app/usecases/answer/dto/generate_answers.py](../ai-agent-service/app/usecases/answer/dto/generate_answers.py), [app/api/schemas/generate_answers.py](../ai-agent-service/app/api/schemas/generate_answers.py) | `GenerateAnswersRequest.requests: Field(min_length=1)` (bỏ `max_length=50`), `AnswerMissingDTO`, `GenerateAnswersResponse.missing`, re-export `AnswerMissingDTO`. |
| [app/config/settings.py](../ai-agent-service/app/config/settings.py), [app/api/routes/ai.py](../ai-agent-service/app/api/routes/ai.py) | `answer_timeout_seconds=120` (per-call), `answer_batch_timeout_seconds=285`, `answer_min_call_seconds=45`, `answer_max_regen_rounds=3` (env `AI_AGENT_ANSWER_MAX_REGEN_ROUNDS`), `answer_max_total_llm_calls: int \| None = None`; bỏ `AI_AGENT_ANSWER_MAX_WORKERS`; wire vào `AnswerDeepSeekProvider` và `GenerateAnswersUsecase` (`max_regen_rounds=settings.answer_max_regen_rounds`). |
| [app/usecases/answer/generate_answers.py](../ai-agent-service/app/usecases/answer/generate_answers.py) | `CHUNK_SIZE=5`, `CHUNK_WORKER_OPTIONS=(3, 5, 7, 10)`, `REGENERATION_RESERVE_SECONDS=60`, `MIN_CALL_REMAINING_SECONDS=45`, `resolve_chunk_workers`, `GenerateAnswersUsecase.execute`/`_run_chunk`, `max_regen_rounds=3` mặc định + `regen_left` theo từng câu, call cap `ceil(N/5)*(1+max_regen_rounds)` (28 câu → 24 call), `missing[].reason` lấy reason cụ thể cuối cùng (fallback `INVALID_ANSWER_REASON`), `WALL_CLOCK_REASON`, `BUDGET_REASON`, trả `200` kèm `answers` + `missing` + `usage`, log `batch_elapsed`/`chunk_elapsed`. |
| [app/usecases/answer/services/provider.py](../ai-agent-service/app/usecases/answer/services/provider.py) | `AnswerLLMProvider.generate_chunk`, `AnswerDeepSeekProvider._call_chunk`, `MAX_TOKENS=12288`, `httpx.Timeout(connect=5, read=max(1, min(120, remaining)), write=10, pool=5)` cho mỗi call, prompt mảng `answers[{id,answer}]`. |
| [app/usecases/answer/services/validation.py](../ai-agent-service/app/usecases/answer/services/validation.py) | `parse_answer_candidate` nhận trực tiếp payload `answer` (`{"choice":...}` / `{"unanswerable":true}`) khớp output provider, không bóc thêm `raw["answer"]`; regression test 2026-12-30. |
| [tests/conftest.py](../ai-agent-service/tests/conftest.py), [test_generate_answers.py](../ai-agent-service/tests/unit/usecases/test_generate_answers.py), [test_answer_provider.py](../ai-agent-service/tests/unit/usecases/test_answer_provider.py), [test_generate_answers_routes.py](../ai-agent-service/tests/integration/test_generate_answers_routes.py) | `FakeAnswerProvider.generate_chunk` trả payload answer trực tiếp; test 28/55/60 item, worker 7 cho 6 chunk, call cap, wall-clock/min-call reason, partial 200, regression thật `AnswerDeepSeekProvider` (5+2 chunk nhận đủ đáp án), 3 vòng regen/câu + reason cụ thể cuối cùng + câu lỗi không chặn câu hợp lệ cùng chunk, env `AI_AGENT_ANSWER_MAX_REGEN_ROUNDS`, timeout/min/max_tokens, log an toàn. |
| [AiAgentAnswerMissingDTO.java](../backend/src/main/java/com/wedu/exam_creation/ai/dto/AiAgentAnswerMissingDTO.java), [AiAgentAnswerGenerationResultDTO.java](../backend/src/main/java/com/wedu/exam_creation/ai/dto/AiAgentAnswerGenerationResultDTO.java) | `AiAgentAnswerMissingDTO(id, reason)`, `missing` với constructor 2-arg tương thích và normalize `null → List.of()`. |
| [practice/usecase/PracticeSubmissionService.java](../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionService.java), [PracticeSubmissionServiceTest.java](../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionServiceTest.java) | `generateBatch` lưu riêng đáp án hợp lệ, bỏ qua ID lạ/trùng, `uncertainReason` → `UNKNOWN`/`FAILED`, `INCOMPLETE_MESSAGE`, `ANSWER_GENERATION_INCOMPLETE` (503) và retry chỉ câu thiếu; `usage.complete` 1 lần. Sau `finishAnswer` đọc lại `findAnswer(id)`, kiểm tra `answer`/`READY`/`updatedAt` rồi mới đưa vào `ready` (thiếu → `ANSWER_UNAVAILABLE` có kiểm soát, tránh NPE `shortAnswerFingerprint`); regression `test_complete_033`/`034`. |
| [practice/infrastructure/PracticeRepositoryImpl.java](../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImpl.java), [application.yml](../backend/src/main/resources/application.yml) | `REQUEST_NANOS=340s`, `ANSWER_NANOS=300s`, lease `360s`, `answer-timeout-seconds: 300`. |
| [DraftUsecase.java](../backend/src/main/java/com/wedu/exam_creation/draft/usecase/DraftUsecase.java), [ExamUsecase.java](../backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamUsecase.java) | Chặn `questionsCount > 100` (`Tối đa 100 lệnh hỏi`). |
| `frontend/presentation/schemas/{draft,generate}.schema.ts`, `frontend/presentation/hooks/Generate/Child/{useExamStructure,useAlreadyStructure}.ts`, `frontend/infrastructure/repositories/PracticeRepositoryImpl.ts` | `.max(100, "Tối đa 100 lệnh hỏi")`, BFF Axios `350000`ms. |
| [ai-agent-service/docs/contracts/generate-answers.md](../ai-agent-service/docs/contracts/generate-answers.md) | Contract chunk 5, env per-call/min-call/regen 3 vòng mỗi câu, trần 100 lệnh hỏi, chuỗi timeout, partial `200` + `missing` với reason cụ thể cuối cùng. |

## Chẩn đoán BadGateway và llm call động — 2026-12-28

| File | Symbol / nội dung |
| --- | --- |
| [app/config/settings.py](../ai-agent-service/app/config/settings.py) | `answer_max_total_llm_calls: int \| None = None`; `Settings.from_env` chỉ parse `AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS` khi env có giá trị. |
| [app/usecases/answer/generate_answers.py](../ai-agent-service/app/usecases/answer/generate_answers.py) | Giai đoạn lịch sử: `call_cap = len(ids) * (1 + max_regen_rounds)`, thu thập `failure_reasons`; `_failure` đã bị thay bởi trả partial `missing` ở mục 2026-12-29/30. |
| [app/usecases/answer/services/provider.py](../ai-agent-service/app/usecases/answer/services/provider.py) | `AnswerLLMProvider.generate_chunk(..., failure_reasons)`; `AnswerDeepSeekProvider._call_chunk` trả reason và log an toàn HTTP status/loại timeout; `AnswerBatchTimeout`. |
| [AiAgentAnswerGenerationAdapter.java](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentAnswerGenerationAdapter.java) | `describeErrorBody`, `truncate`; log `RestClientResponseException` (`detail.message`, tối đa 5 `missing[].reason` ≤200 ký tự) và `ResourceAccessException` (loại cause). |
| [test_generate_answers.py](../ai-agent-service/tests/unit/usecases/test_generate_answers.py), [test_answer_provider.py](../ai-agent-service/tests/unit/usecases/test_answer_provider.py), [tests/conftest.py](../ai-agent-service/tests/conftest.py) | Test batch 28 câu có regenerate/call cap override/default động, reason HTTP 502/timeout; `FakeAnswerProvider` nhận `failure_reasons` (kỳ vọng 502 đã đổi sang partial ở mục 2026-12-30). |
| [AiAgentAnswerGenerationAdapterTest.java](../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AiAgentAnswerGenerationAdapterTest.java) | `test_generateAnswers_005` (502 JSON có cấu trúc), `006` (502 HTML proxy) và `007` (200 partial kèm `missing`), kiểm log có thông tin và không lộ secret/payload. |

## Chuyển sinh đáp án sang ai-agent-service — 2026-12-28

| File | Symbol / nội dung |
| --- | --- |
| [app/config/settings.py](../ai-agent-service/app/config/settings.py) | `Settings.from_env`; env `AI_AGENT_ANSWER_TIMEOUT_SECONDS` (120), `AI_AGENT_ANSWER_BATCH_TIMEOUT_SECONDS` (285), `AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS` (động). Xem mục 2026-12-29. |
| [app/usecases/answer/dto/generate_answers.py](../ai-agent-service/app/usecases/answer/dto/generate_answers.py), [app/api/schemas/generate_answers.py](../ai-agent-service/app/api/schemas/generate_answers.py) | `AnswerGenerationRequest/Item`, `AnswerGenerationResponse`, `AnswerItem`, `AggregatedUsage`, `AnswerMissingError`; `min_length=1`, ≤12 ảnh, ≤24 MiB/câu. |
| [app/usecases/answer/services/validation.py](../ai-agent-service/app/usecases/answer/services/validation.py) | `validate_request_item`, `validate_answer`, `parse_answer_candidate` (khớp `PracticeRules.validateGeneratedAnswer`, `AnswerContentService`). |
| [app/usecases/answer/services/provider.py](../ai-agent-service/app/usecases/answer/services/provider.py) | `AnswerDeepSeekProvider`, `AnswerBatchTimeout`; 1 call/chunk/vòng, `finish_reason == "stop"`, `max_tokens=12288`. Xem mục 2026-12-29. |
| [app/usecases/answer/generate_answers.py](../ai-agent-service/app/usecases/answer/generate_answers.py) | `GenerateAnswersUsecase.execute`: chunk 5, regenerate item lỗi/thiếu, wall guard 285s, `LLMUsage.merge`; fail-fast 502 đã được thay bởi partial ở mục 2026-12-30. |
| [app/usecases/generation/services/llm.py](../ai-agent-service/app/usecases/generation/services/llm.py) | `LLMUsage.merge`. |
| [app/api/routes/ai.py](../ai-agent-service/app/api/routes/ai.py), [app/main.py](../ai-agent-service/app/main.py), [tests/conftest.py](../ai-agent-service/tests/conftest.py) | `POST /ai/generate-answers`, `answer_provider` DI, fixture; tests mới [test_generate_answers.py](../ai-agent-service/tests/unit/usecases/test_generate_answers.py), [test_answer_provider.py](../ai-agent-service/tests/unit/usecases/test_answer_provider.py), [test_generate_answers_routes.py](../ai-agent-service/tests/integration/test_generate_answers_routes.py). |
| [docs/contracts/generate-answers.md](../ai-agent-service/docs/contracts/generate-answers.md) | Contract endpoint, env, validation, partial 200 + `missing`, lỗi 401/422/502. |
| [ai/dto/AiAgentAnswerRequestDTO.java](../backend/src/main/java/com/wedu/exam_creation/ai/dto/AiAgentAnswerRequestDTO.java), [AiAgentAnswerItemDTO.java](../backend/src/main/java/com/wedu/exam_creation/ai/dto/AiAgentAnswerItemDTO.java), [AiAgentAnswerGenerationResultDTO.java](../backend/src/main/java/com/wedu/exam_creation/ai/dto/AiAgentAnswerGenerationResultDTO.java) | DTO request/response batch giữa Java và agent. |
| [ai/properties/AiAgentProperties.java](../backend/src/main/java/com/wedu/exam_creation/ai/properties/AiAgentProperties.java), [application.yml](../backend/src/main/resources/application.yml) | `ai.agent.answer-timeout-seconds: 300`; `/ai/generate-missing-question` giữ `timeout-seconds: 120`. |
| [ai/usecase/AiAgentAnswerGenerationAdapter.java](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentAnswerGenerationAdapter.java), [AiAgentAnswerGenerationAdapterTest.java](../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AiAgentAnswerGenerationAdapterTest.java) | HTTP `POST /ai/generate-answers`, connect 5s/read 300s, map lỗi `AIGenerationException`. |
| [practice/usecase/PracticeSubmissionService.java](../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionService.java), [PracticeSubmissionServiceTest.java](../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionServiceTest.java) | `resolve`/`generateBatch`/`buildRequests`/`failAll`, `REQUEST_NANOS=340s`, `ANSWER_NANOS=300s`, usage 1 lần, S3 → `imageDataUrls`; partial/retry ở mục 2026-12-30, fail-fast chỉ còn cho lỗi transport/crash. |
| [practice/infrastructure/PracticeRepositoryImpl.java](../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImpl.java) | `claimAnswer` lease `now.plusSeconds(360)`. |
| [ai/usecase/AIAnswerGenerationServiceTest.java](../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationServiceTest.java) | bổ sung ca `finish_reason=length` → `BadRequestException("AI chưa trả lời đầy đủ")` vẫn ghi usage. |

## ai-agent-service: agent verify câu hỏi thiếu — 2026-12-25

| File | Symbol / nội dung |
| --- | --- |
| [app/config/settings.py](../ai-agent-service/app/config/settings.py) | `Settings.from_env`; env: `AI_AGENT_INTERNAL_API_KEY`, `DEEPSEEK_API_KEY`, `DEEPSEEK_BASE_URL`, `DEEPSEEK_MODEL`, `AI_AGENT_TIMEOUT_SECONDS`, `AI_AGENT_MAX_REGEN_ROUNDS`, `AI_AGENT_MAX_TOTAL_LLM_CALLS`. |
| [app/api/dependencies/auth.py](../ai-agent-service/app/api/dependencies/auth.py) | `require_internal_api_key`, header `X-Internal-Api-Key`. |
| [app/usecases/generation/dto/generate_missing_question.py](../ai-agent-service/app/usecases/generation/dto/generate_missing_question.py) | DTO request/response; `AggregatedUsageDTO`; `AIListQuestionsResponse.usage` optional. |
| [app/usecases/generation/generate_missing_question.py](../ai-agent-service/app/usecases/generation/generate_missing_question.py) | `GenerateMissingQuestionUsecase.execute` (agent loop, fail-fast 502). |
| [app/usecases/generation/services/normalization.py](../ai-agent-service/app/usecases/generation/services/normalization.py) | `canonical_question_key`, placeholder/variable checks. |
| [app/usecases/generation/services/validation.py](../ai-agent-service/app/usecases/generation/services/validation.py) | `validate_candidate`, `question_signature`. |
| [app/usecases/generation/services/policy.py](../ai-agent-service/app/usecases/generation/services/policy.py) | `AgentPolicy` (regen/call/batch limits). |
| [app/usecases/generation/services/state.py](../ai-agent-service/app/usecases/generation/services/state.py) | `RequestState`. |
| [app/usecases/generation/services/llm.py](../ai-agent-service/app/usecases/generation/services/llm.py) | `LLMProvider`, `LLMUsage`, `extract_json_object`. |
| [app/usecases/generation/services/provider.py](../ai-agent-service/app/usecases/generation/services/provider.py) | `DeepSeekProvider` (generate/solve, prompt, usage parse). |
| [app/api/routes/ai.py](../ai-agent-service/app/api/routes/ai.py), [app/main.py](../ai-agent-service/app/main.py) | DI provider/policy/usecase; `POST /ai/generate-missing-question`, `GET /health`. |
| [tests/conftest.py](../ai-agent-service/tests/conftest.py), [tests/integration/test_ai_routes.py](../ai-agent-service/tests/integration/test_ai_routes.py), [tests/unit/usecases/test_generate_missing_question.py](../ai-agent-service/tests/unit/usecases/test_generate_missing_question.py) | Contract/auth/422, usage aggregate, duplicate-regenerate, fail-fast unsolvable. |

## Backend nối agent sinh câu thiếu — 2026-12-25

| File | Symbol / nội dung |
| --- | --- |
| [ai/properties/AiAgentProperties.java](../backend/src/main/java/com/wedu/exam_creation/ai/properties/AiAgentProperties.java) | `ai.agent.*` baseUrl/internalApiKey/timeoutSeconds. |
| [ai/dto/AiAgentUsageDTO.java](../backend/src/main/java/com/wedu/exam_creation/ai/dto/AiAgentUsageDTO.java), [ai/dto/AiAgentGenerationResultDTO.java](../backend/src/main/java/com/wedu/exam_creation/ai/dto/AiAgentGenerationResultDTO.java) | DTO usage/result nội bộ adapter. |
| [ai/usecase/AiAgentQuestionGenerationAdapter.java](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentQuestionGenerationAdapter.java) | `generateQuestions` POST agent-service, header nội bộ, timeout, map lỗi `AIGenerationException`. |
| [ai/usecase/AiUsageService.java](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiUsageService.java) | overload `complete(...)` cho aggregated usage. |
| [common/dto/ai/response/AIListQuestionsResponseDTO.java](../backend/src/main/java/com/wedu/exam_creation/common/dto/ai/response/AIListQuestionsResponseDTO.java) | thêm `usage` optional. |
| [question/usecase/QuestionService.java](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java) | `generateQuestionsViaAgent` + begin/complete usage (option a) cho nhánh sinh câu thiếu. |
| [question/usecase/QuestionServiceTest.java](../backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServiceTest.java) | cập nhật mock adapter/usage. |

## Tách câu trùng cấu hình khi thiếu câu — 2026-12-24

[QuestionService.findQuestionsWithSameConfig](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java) tách từ `allQuestionsInLessons` các câu khớp sáu trường cấu hình của `GenerateQuestionRequestDTO` (`chapterId`, `lessonId`, `exerciseType`, `questionType`, `difficultyLevel`, `learningOutcome ∈ learningOutcomes`; bỏ qua `numberOfQuestions`, tên chương/bài và `status`); `matchesConfig` là điều kiện dùng chung với vòng lặp chọn câu trong `generateExamQuestions`. Danh sách được map qua `QuestionDTOMapper.entityToCommonDTO` và gán vào `GenerateQuestionRequestDTO.existingQuestions` trước khi gọi `AIQuestionGenerationService.generateQuestions`; `ReviewPendingQuestionUsecase.generationRequest` truyền `List.of()`. Chữ ký `generateQuestions` và prompt AI giữ nguyên. [QuestionServiceTest](../backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServiceTest.java) bổ sung năm ca 033–037. Không đổi repository, HTTP API, schema hay luồng AI.

## Chấm điểm theo tỷ lệ định dạng 45/40/15 — 2026-12-21

[MatrixAllocation.pointsForType](../backend/src/main/java/com/wedu/exam_creation/common/util/MatrixAllocation.java) là symbol dùng chung cho điểm phần theo cấu hình tỷ lệ định dạng. [PracticeRules.grade](../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeRules.java) gọi symbol này trong luồng chấm. [MatrixAllocationTest](../backend/src/test/java/com/wedu/exam_creation/common/util/MatrixAllocationTest.java), [PracticeRulesTest](../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeRulesTest.java) và [PracticeGradingServiceTest](../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeGradingServiceTest.java) bao phủ điểm mới, số lượng động và chấm lại.

## Phân bổ lệnh hỏi khi tạo đề — 2026-12-21

Thêm [MatrixAllocation](../backend/src/main/java/com/wedu/exam_creation/common/util/MatrixAllocation.java) (weight, allocate, validateMatrix, Allocation), [MatrixAllocationTest](../backend/src/test/java/com/wedu/exam_creation/common/util/MatrixAllocationTest.java), [questionCommandCount](../frontend/presentation/utils/questionCommandCount.ts). DraftUtil thêm validateMatrix, thay createMatrixConfig/createLevelConfig bằng utility chung. MatrixExportData.totalQuestions đổi thành totalCommands trong exporter nội bộ. Wire DTO giữ nguyên.

## Gộp result vào ExamAttempts — 2026-12-20

- [ExamAttemptDocument](../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/document/ExamAttemptDocument.java): thêm result nhúng, bỏ resultId/scores cấp ngoài.
- [PracticeModels](../backend/src/main/java/com/wedu/exam_creation/practice/domain/PracticeModels.java): total trong Result lưu Decimal128.
- [PracticeRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImpl.java): đọc snapshot trực tiếp, ghi result với một cập nhật document, kiểm tra dữ liệu tách riêng khi khởi tạo.
- Xóa ExamResultEntity.java và ExamResultDocument.java.
- [PracticeRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImplTest.java): kiểm tra kết quả nhúng, BSON, giữ điểm khi lỗi và nhận diện schema cũ.
- [Hướng dẫn chuyển đổi dữ liệu](database-schema.md#chuyển-đổi-từ-examresults-sang-result-nhúng) giữ mọi bản ghi lần làm trước khi drop ExamResults.

## Đồng bộ hết hạn PLUS — 2026-12-20

| File | Thay đổi |
| --- | --- |
| IUserRepository.java | Thêm contract expirePlusAccounts(Instant). |
| UserRepositoryImpl.java | Atomic conditional updateMulti tài khoản PLUS đã hết hạn. |
| UserJobs.java | Job fixedDelay 60s, Clock UTC, retry vào lần chạy kế tiếp khi lỗi. |
| UserIndexConfig.java | Tạo compound index accountType/plusExpiresAt. |
| UserRepositoryImplTest.java | Kiểm tra điều kiện và update chính xác, chạy lại khi không còn bản ghi đủ điều kiện. |
| UserJobsTest.java | Kiểm tra thời gian hiện hành và retry sau lỗi. |
| UserIndexConfigTest.java | Kiểm tra compound index. |
| BackendApplicationTests.java | Xác minh wiring khi VNPay tắt, mock DB mutation và index. |

[UserJobs](../backend/src/main/java/com/wedu/exam_creation/user/usecase/UserJobs.java), [UserIndexConfig](../backend/src/main/java/com/wedu/exam_creation/user/infrastructure/UserIndexConfig.java). Không đổi HTTP API, DTO hoặc frontend.

## Practice storage — 2026-12-20

Lượt refactor trước từng thêm ExamResultEntity và ExamResultDocument; hai file đã được xóa ở lượt gộp result vào ExamAttempts. Cập nhật ExamAttemptEntity/Document, QuestionAnswerEntity/Document, PracticeModels, IPracticeRepository.scheduleRegrade/reviseAnswer/finishAttempt, PracticeRepositoryImpl, PracticeDTOs.Review (thay Revision), Edit, AnswerDetail, AttemptDetail, AnswerReviewController, AnswerReviewUsecase, PracticeUsecase, PracticeSubmissionService, PracticeRules, PracticeGradingService và PracticeJobs. Frontend cập nhật PracticeService.review, AnswerDetail/AttemptDetail/PracticeResult/PracticeScore trong practice.entity.ts, useAnswerReview, useAnswerEditor, moderator answers page và result page. Tests tương ứng trong [practice tests](../backend/src/test/java/com/wedu/exam_creation/practice) bao gồm bộ fixture, controller/usecase và repository. [Schema](database-schema.md#dữ-liệu-làm-đề--2026-12-20).

| File | Nội dung thay đổi |
| --- | --- |
| ExamResultEntity.java / ExamResultDocument.java | Model tách riêng ở lượt trước, hiện đã xóa. |
| ExamAttemptEntity.java / ExamAttemptDocument.java | Bỏ history, lưu result nhúng trong document, có cờ chấm lại. |
| QuestionAnswerEntity.java / QuestionAnswerDocument.java | Bỏ snapshot câu và revision, dùng updatedAt; document thêm cờ chấm lại. |
| PracticeRepositoryImpl.java | Index, CAS, kiểm tra schema cũ, đọc/lưu result nhúng, transaction kiểm tra reference và lập lịch bài liên quan. |
| IPracticeRepository.java | Contract CAS và scheduleRegrade. |
| PracticeModels.java | Bỏ answerId/answerRevision của Score, signature của Result. |
| PracticeDTOs.java | UpdatedAt trong Review/Edit/AnswerDetail; bỏ history trong AttemptDetail. |
| AnswerReviewController.java | Nhận updatedAt thay revision. |
| AnswerReviewUsecase.java | Đọc câu trực tiếp từ QuestionService, kiểm tra updatedAt. |
| PracticeSubmissionService.java | Tra đáp án theo ID và dùng snapshot bài nộp để gọi AI. |
| PracticeGradingService.java / PracticeRules.java | Tra reference theo questionId, fingerprint cache theo updatedAt, tạo kết quả gọn. |
| PracticeJobs.java | Điều phối cờ thay đổi đáp án và chấm lại, giữ điểm khi lỗi qua repository. |
| PracticeUsecase.java | Dựng DTO kết quả hiện hành và chi tiết scores. |
| PracticeFixtures.java | Fixture dùng ID trực tiếp và updatedAt. |
| PracticeRepositoryImplTest.java | CAS timestamp, BSON snapshot/index/query, ghi result nhúng, cờ chấm lại, giữ điểm lỗi, nhận diện schema cũ. |
| AnswerReviewControllerTest.java / AnswerReviewUsecaseTest.java | Payload updatedAt, xung đột và đọc câu qua QuestionService. |
| PracticeControllerTest.java / PracticeUsecaseTest.java | Response kết quả hiện hành và ký URL snapshot. |
| PracticeGradingServiceTest.java / PracticeRulesTest.java | Cache câu ngắn và điểm theo reference hiện hành. |
| PracticeSubmissionServiceTest.java / PracticeJobsTest.java | Sinh/chấm theo questionId, xử lý lỗi chấm lại. |
| frontend/domain/entities/practice.entity.ts | Đồng bộ DTO kết quả và duyệt. |
| frontend/presentation/services/PracticeService.ts | Gửi updatedAt trong review. |
| frontend/presentation/hooks/Moderator/useAnswerEditor.ts | Gửi updatedAt trong payload multipart. |
| frontend/presentation/hooks/Moderator/useAnswerReview.ts | Gửi updatedAt khi duyệt. |
| frontend/app/(site)/moderator/answers/page.tsx | Key card dựa trên updatedAt. |
| frontend/app/(site)/exam/attempts/[attemptId]/page.tsx | Bỏ lịch sử các bản cập nhật điểm, giữ chi tiết kết quả mới nhất. |

Các tài liệu được đồng bộ trong cùng thay đổi: `development-decisions.md` (quyết định), `database-schema.md` (schema/reset), `architecture.md` (transaction), `business-flows.md` (trình tự), `module-map.md` (call graph), `api-reference.md` (DTO), `current-status.md` (trạng thái/validation), `tech-stack.md` (yêu cầu MongoDB) và `source-catalog.md` (inventory).

## Model ma trận dùng chung — 2026-12-02

Chuyển MatrixItemEntity/MatrixDetailItemEntity từ draft sang common/domain/entity; chuyển MatrixItemDocument/MatrixDetailItemDocument sang common/infrastructure/document. Xóa bốn ExamMatrix*Entity/Document trùng lặp. Cập nhật hai lesson entity, hai lesson document, hai update payload, DraftDTOMapper và DraftUsecase cùng bảy test draft/exam. Thêm MatrixItemDocumentTest/MatrixDetailItemDocumentTest cho BSON legacy và roundtrip. Inventory common/draft/exam bên dưới đã đồng bộ.

## Chuẩn hóa email đầu vào và OTP email — 2026-12-02

Symbols cập nhật: frontend/presentation/schemas/auth.schema.ts:normalizedEmail; backend common/dto/user/request/NewUserRequestDTO.setEmail; user/dto/request/LoginUserRequestDTO.setEmail; auth/usecase/AuthUsecase.login; auth/infrastructure/document/OtpRateLimitDocument.email; auth/infrastructure/repository/VerificationRepositoryImpl.reserveEmail. Thêm NewUserRequestDTOTest và LoginUserRequestDTOTest; cập nhật AuthUsecaseTest, VerificationRepositoryImplTest.

## Symbols upload nhiều file — 2026-11-29

Thêm [questionBankUpload.ts](../frontend/presentation/utils/questionBankUpload.ts): QuestionBankUploadStatus, QuestionBankUploadEntry, createUploadEntries, uploadQuestionBankFiles. Thêm [QuestionBankUploadList](../frontend/presentation/components/QuestionBank/QuestionBankUploadList.tsx); đổi useUploadToQuestionBank sang danh sách và nối page /upload. API/service/repository/backend không đổi. [Báo cáo](multi-file-upload-report.md).

## Inventory chấm trả lời ngắn AI — 2026-12-01

Thêm AIShortAnswerGradingService.grade/version, GradeShortAnswerRequestDTO, AIShortAnswerGradeDTO và PracticeGradingService.grade. Thêm PracticeModels.ShortAnswerEvaluation, ExamAttemptEntity/ExamAttemptDocument.shortAnswerEvaluations, IPracticeRepository/PracticeRepositoryImpl.saveShortAnswerEvaluations; PracticeRules.shortAnswerFingerprint thay normalized/shortCorrect cho luồng chấm ngắn. AIAnswerGenerationService.request tái sử dụng provider cho sinh đáp án/chấm; PracticeSubmissionService/PracticeJobs dùng grader chung. Tests1–1 cho services mới, cập nhật tests Rules/Submission/Jobs/Repository và fixture; xem [toàn bộ31 files](short-answer-ai-grading-report.md).

## Symbols xác nhận ngay tại preview — 2026-12-01

[usePracticeEntry](../frontend/presentation/hooks/Exam/usePracticeEntry.ts) thêm confirmationOpen/openConfirmation/closeConfirmation/confirmStart. [PracticeEntry](../frontend/presentation/components/Exam/PracticeEntry.tsx) đổi action thành button và mount [PracticeStartDialog](../frontend/presentation/components/Exam/PracticeStartDialog.tsx) có backdrop blur. [usePractice](../frontend/presentation/hooks/Exam/usePractice.ts) nhận marker QueryClient một lần để bắt đầu ngay sau xác nhận preview; giữ direct fallback. Không thêm route/DTO/model/backend API. [Inventory/validation](practice-preview-confirmation-report.md).

## Symbols xác nhận làm bài — 2026-12-01

Thêm [PracticeStartDialog](../frontend/presentation/components/Exam/PracticeStartDialog.tsx) với props onConfirm/onCancel. [usePractice](../frontend/presentation/hooks/Exam/usePractice.ts) thêm needsStartConfirmation/cancelStart, start dùng eligibility guard. [PracticePage](<../frontend/app/(site)/exam/[examId]/practice/page.tsx>) thay ready card bằng dialog. Không đổi route/model/DTO/API. [Inventory/validation](practice-start-confirmation-report.md).

## Symbols giao diện lịch sử — 2026-11-30

Thêm [AttemptHistoryCard](../frontend/presentation/components/Exam/AttemptHistoryCard.tsx) nhận AttemptSummary và render metadata/score/link. [HistoryPage](<../frontend/app/(site)/exam/attempts/page.tsx>) dùng card và PracticeShell wide; [useAttemptHistory](../frontend/presentation/hooks/Exam/useAttemptHistory.ts) cung cấp totalPages/canPrevious/canNext/previousPage/nextPage cho UI, giữ cache/filter/service contract. Không thêm route/model/DTO. [Files/validation](attempt-history-ui-report.md).

## Presentation điểm vào làm đề — 2026-11-30

Thêm [usePracticeEntry](../frontend/presentation/hooks/Exam/usePracticeEntry.ts): di chuyển query/auth từ [PracticeEntry](../frontend/presentation/components/Exam/PracticeEntry.tsx), trả query cùng isTeacher. [Exam page](<../frontend/app/(site)/exam/[examId]/page.tsx>) đặt card riêng trong sidebar. Không đổi public API/model/DTO. [Toàn bộ files và validation](practice-entry-ui-report.md).

## Symbols màu lựa chọn đúng/sai — 2026-11-30

Thêm QuestionAnswerFeedback/questionAnswerFeedback tại presentation/utils/answerFeedback.ts; resultPresentation thêm answerFeedbackStyles và correct trở lại emerald. PracticeQuestion thêm feedback optional, PracticeAnswerOption thêm feedback optional; AttemptResultQuestion cung cấp feedback. Không đổi route/DTO/model backend hoặc state chấm điểm. [Từng file/validation](answer-selection-feedback-report.md).

## Symbols UI kết quả và tracking — 2026-11-30

Thêm QuestionTrackerGrid, QuestionTrackerItem/QuestionTrackerStateStyle; AttemptResultTracker, AttemptResultQuestion; resultStateStyles/resultLegendStates; useQuestionNavigation; attemptQuestionState/attemptResultSummary/formatPracticePoints và AttemptQuestionState/AttemptQuestionResult. useAttemptResult trả thêm summary/activeId/goToQuestion, giữ query/retry/retryAnswers. usePracticeProgress và PracticeQuestionTracker dùng hook/grid chung, giữ contract hiện có. Không thêm/xóa route/DTO/model backend. [Từng file/validation](attempt-result-ui-report.md).

## Symbols heading phần làm đề — 2026-11-30

Thêm PracticeQuestionSection/practiceQuestionSections trong presentation/utils/practiceProgress.ts; usePracticeProgress trả thêm sections. PracticeQuestion thêm showType?:boolean (default true), PracticePage nhóm render theo sections và đặt false. Không thêm route/model/API hoặc đổi state trả lời/chấm. [Đường dẫn và validation](practice-section-headings-report.md).

## Symbols loading tạo đề và đáp án — 2026-11-30

[Loader](../frontend/presentation/components/layout/Loader.tsx) thêm message/description optional và accessible status, vẫn hỗ trợ `<Loader />` cũ. useMatrixDetails thêm submitting ref/guards và kiểm response tạo đề; usePractice thêm inFlight/isNavigating, onSettled release khi lỗi/chưa có result; useAttemptResult thêm retryAnswers và kiểm response retry. Ba pages dùng component Loader hiện có khi bận, bỏ thông báo chờ inline trên trang làm đề. Không thêm/xóa route/model hoặc API công khai. [Inventory13 files](ai-loading-ui-report.md).

## Symbols module AI sinh đáp án — 2026-11-30

Chuyển AnswerGenerationService → [AIAnswerGenerationService](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationService.java), PracticeImageService → [AIImageService](../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/AIImageService.java) và tests tương ứng sang ai. Thêm [AIAnswerGenerationConfig.aiAnswerExecutor](../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/AIAnswerGenerationConfig.java), GenerateAnswerRequestDTO, AIAnswerResponseDTO trong common/dto/ai. Bỏ PracticeSchedulingConfig.practiceAnswerExecutor; PracticeSubmissionService nhận service/bean mới, map DTO và gọi PracticeRules.validateGeneratedAnswer. Không đổi HTTP route/DTO công khai hoặc model Mongo. [Toàn bộ paths trước/sau và validation](ai-answer-module-refactor-report.md).

## Symbols trang làm đề — 2026-11-29

Thêm PracticeAnswerOption (native radio label), PracticeQuestionTracker; thêm usePracticeProgress và util practiceProgress/practiceResponseState/practiceQuestionAnchor cùng types PracticeProgressItem/PracticeResponseState. PracticeShell thêm props tùy chọn wide/backHref/backLabel; usePractice trả thêm progress. PracticeQuestion dùng option chung cho nhánh tương tác; read-only không tạo controls. Không thêm/xóa route, DTO backend hoặc model lưu trữ. [Đường dẫn từng file và validation](practice-ui-implementation-report.md).

## Contract UI bỏ action needs-attention — 2026-11-29

AnswerReviewCard bỏ nút Cần xử lý; processingAction giới hạn save/approve, onReview chỉ approve. useAnswerReview mutation/save/review và notice tương ứng chỉ phục vụ save/approve. Không thêm/xóa route/model/symbol backend. [Files/validation](current-status.md#bỏ-nút-cần-xử-lý-khi-duyệt-đáp-án--2026-11-29).

## Inventory content đáp án — 2026-11-29

Thêm [AnswerContentService](../backend/src/main/java/com/wedu/exam_creation/practice/usecase/AnswerContentService.java): content/withContent/references/validate/images/display/prepareEdit/cleanup, test1–1 AnswerContentServiceTest. PracticeModels.Answer thêm content và constructor7 tham số tương thích legacy; PracticeUsecase thêm displayAnswer/displayResult và dependency contents; AnswerReviewUsecase thêm overload edit multipart; AnswerReviewController thêm editWithImages. Prompt/validation thay đổi trong AIAnswerGenerationService/PracticeRules.

Frontend thêm [answerContent](../frontend/presentation/utils/answerContent.ts) và [useQuestionContentEditor](../frontend/presentation/hooks/Moderator/useQuestionContentEditor.ts). Đổi types/render/editor/review/service/BFF; usePendingQuestionEdit dùng hook chung. [Danh sách35 files và test cập nhật](answer-content-implementation-report.md#files-thay-đổi).

## Symbols submit đồng bộ — 2026-11-29

Thêm [PracticeSubmissionService.complete](../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionService.java), [PracticeProcessingException](../backend/src/main/java/com/wedu/exam_creation/practice/domain/PracticeProcessingException.java) và [PracticeExceptionHandler.processing](../backend/src/main/java/com/wedu/exam_creation/practice/controller/PracticeExceptionHandler.java). PracticeDTOs xóa Submitted, thêm ProcessingError; controller/usecase submit/retry trả AttemptDetail. IPracticeRepository/adapter: claimAnswer nhận ID, thêm claimSubmission/expireAttemptClaims, finishAttempt trả entity cập nhật nguyên tử. AIAnswerGenerationConfig cung cấp aiAnswerExecutor (đã chuyển từ PracticeSchedulingConfig); bỏ PracticeJobs.generateAnswers và dependency AI, giữ gradeAttempts. Tests mới PracticeSubmissionServiceTest/PracticeExceptionHandlerTest và cập nhật năm class test tương ứng. FE đổi response/service/hook/BFF/loading/timeout trong tám file. [Danh sách đầy đủ từng file](practice-synchronous-submit-report.md#files-thay-đổi).

## Symbols UI duyệt đáp án — 2026-11-29

Thêm [AnswerReviewCard](../frontend/presentation/components/Moderator/AnswerReviewCard.tsx); /moderator/answers bỏ PracticeShell và dùng layout cha. PracticeQuestion thêm embedded; AnswerEditor thêm onCancel/saving; useAnswerReview thêm refresh/save/review, notice/pageSize/total/totalPages để page chỉ render. Không thêm route/model hoặc đổi HTTP contract. [Inventory/validation](answer-review-ui-report.md).

## Symbols transaction sinh đề — 2026-11-29

Thêm ExamPersistenceService.save(ExamEntity,List<NewQuestionDTO>); thêm QuestionService.savePendingQuestions/notifyGeneratedQuestions; ExamGeneratedDTO thêm pendingQuestions và giữ constructor hai tham số tương thích call sites nội bộ. ExamUsecase constructor nhận writer. Không đổi route, DTO trả HTTP hoặc schema. Tests thêm ExamPersistenceServiceTest/ExamTransactionTestSupport, cập nhật ExamUsecaseTest/QuestionServiceTest theo behavior prepare không ghi DB. [Danh sách file](exam-generation-transaction-report.md).

## Inventory làm bài và đáp án — 2026-11-29

Module Java mới ở [practice](../backend/src/main/java/com/wedu/exam_creation/practice); test 1-1 theo production class có behavior ở [practice tests](../backend/src/test/java/com/wedu/exam_creation/practice). Frontend thêm các trang làm bài, kết quả, lịch sử, review; hooks/services/types/repository/usecase và BFF allowlist tương ứng. [Danh sách từng file kèm vai trò](practice-implementation-report.md#danh-sách-file).

## Bổ sung test admin — 2026-11-20

Lượt rà soát lại chuẩn hóa hậu tố số test xuyên suốt từng class, không reset theo production method: AdminControllerTest001–044 và AdminUsecaseTest001–039. Không đổi production symbols hoặc assertions; targeted105/105 và scoped Spotless apply/check đạt. Full suite không chạy lại trong lượt đổi tên. [Chi tiết](admin-test-rule-alignment-report.md#rà-soát-lại-và-chuẩn-hóa-số-thứ-tự--2026-11-20).

Thêm2 test class cùng package và tương ứng production1–1: [AdminControllerTest](../backend/src/test/java/com/wedu/exam_creation/admin/controller/AdminControllerTest.java), [AdminUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/admin/usecase/AdminUsecaseTest.java). Tổng83 methods/105 cases: controller56, usecase49; targeted105/105 đạt. Full997 cases còn3 lỗi ngoài admin và7 skipped. Phạm vi là package admin quản lý tài khoản; không sửa AI, payment/AdminTransaction hoặc shared user classes. Không đổi production symbols/routes/DTO/schema. [Inventory, rules và validation](admin-test-rule-alignment-report.md).

## Chuẩn hóa và bổ sung test exam — 2026-11-20

Module exam có 7 test class cùng package, tương ứng production class 1–1: [ExamControllerTest](../backend/src/test/java/com/wedu/exam_creation/exam/controller/ExamControllerTest.java), [ExamUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/exam/usecase/ExamUsecaseTest.java), [ExamServiceTest](../backend/src/test/java/com/wedu/exam_creation/exam/usecase/ExamServiceTest.java), [ExamRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/exam/infrastructure/repository/ExamRepositoryImplTest.java), [ExamResponseDTOMapperTest](../backend/src/test/java/com/wedu/exam_creation/exam/dto/mapper/ExamResponseDTOMapperTest.java), [ExamCommonDraftDTOMapperTest](../backend/src/test/java/com/wedu/exam_creation/exam/dto/mapper/ExamCommonDraftDTOMapperTest.java), [ExamMapperTest](../backend/src/test/java/com/wedu/exam_creation/exam/infrastructure/mapper/ExamMapperTest.java). ExamMatrixUsecaseTest đổi thành ExamUsecaseTest, giữ đủ4 cases snapshot cũ. Tổng87 methods/94 invocations, targeted94/94 đạt; full892 cases còn3 lỗi ngoài exam và7 skipped. Không đổi production symbols/routes/DTO/schema. [Inventory, rules và validation](exam-test-rule-alignment-report.md).

## Bổ sung test chapter — 2026-11-20

Thêm 6 test class cùng package, 1–1 production class: [ChapterControllerTest](../backend/src/test/java/com/wedu/exam_creation/chapter/controller/ChapterControllerTest.java), [ChapterUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/chapter/usecase/ChapterUsecaseTest.java), [ChapterServiceTest](../backend/src/test/java/com/wedu/exam_creation/chapter/usecase/ChapterServiceTest.java), [ChapterRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/chapter/infrastructure/repository/ChapterRepositoryImplTest.java), [ChapterDTOMapperTest](../backend/src/test/java/com/wedu/exam_creation/chapter/dto/mapper/ChapterDTOMapperTest.java), [ChapterMapperTest](../backend/src/test/java/com/wedu/exam_creation/chapter/infrastructure/mapper/ChapterMapperTest.java). Tổng58 methods/63 cases, targeted63/63 đạt. Full802 cases còn3 lỗi ngoài chapter và7 skipped; không đổi production symbols/routes/DTO/schema. [Inventory chi tiết, rules và validation](chapter-test-rule-alignment-report.md).

## Bổ sung test draft — 2026-11-20

Thêm 7 test class đúng package theo production class 1–1, 136 cases; không đổi production symbols/routes/DTO/schema. [Inventory từng file, rules, validation và giới hạn](draft-test-rule-alignment-report.md). Targeted136 cases đạt; clean full739 cases có3 lỗi ngoài draft đã được ghi nhận, không coi toàn suite đạt.

## Chuẩn hóa test auth — 2026-11-20

Test auth được gộp/đổi tên và chuyển package theo production class; tên method `test_<method>_<NNN>`, DisplayName tiếng Việt và fixtures cố định. Không đổi production symbols/routes/DTO/schema. Xem [inventory đầy đủ và validation](auth-test-rule-alignment-report.md).

## Shared ADMIN UI và transaction styling — 2026-11-19

Thêm [AdminPageHeader](../frontend/presentation/components/Admin/AdminPageHeader.tsx) cho transactions/users/ai; thêm [AdminPagination](../frontend/presentation/components/Admin/AdminPagination.tsx) cho transactions/users; thêm transactionStatusClass trong [transactionDisplay](../frontend/presentation/utils/transactionDisplay.ts). Cập nhật TransactionSearchPage, TransactionFilters, TransactionTable và hai page tham chiếu để dùng component chung. Không đổi route/DTO/model; [inventory từng file và validation](current-status.md#đồng-bộ-style-quản-lý-giao-dịch-với-admin--2026-11-19).

## Entry point tra cứu giao dịch — 2026-11-19

[TransactionSearchPage tại trang chính](../frontend/app/(site)/admin/transactions/page.tsx) thay TransactionManagementPage trung gian, dùng useAdminTransactions và TransactionFilters/TransactionTable hiện có. [Trang search cũ](../frontend/app/(site)/admin/transactions/search/page.tsx) chỉ redirect về /admin/transactions, không render hook/list lần hai. Không đổi API/model. [Validation](current-status.md#mở-trực-tiếp-tra-cứu-giao-dịch--2026-11-19).

## Inventory gỡ refund/tra cứu DB — 2026-11-19

[Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md) là inventory hiện hành và liệt kê từng file đã xóa/sửa/thêm. Inventory/số liệu lịch sử bên dưới không còn đại diện module refund. Backend/Frontend refund symbols/routes không còn tồn tại. QuestionServicePlusAccessTest mới bảo vệ current PLUS/active guard sau khi gỡ RefundAiService.

## Frontend origin cho Google/OTP qua proxy — 2026-11-18

- [frontend/app/api/auth/flow.ts](../frontend/app/api/auth/flow.ts): thêm `getFrontendOrigin`; `requireSameOrigin` dùng frontend origin cấu hình.
- [frontend/app/api/auth/google/callback/route.ts](../frontend/app/api/auth/google/callback/route.ts): redirect thành công/OTP/lỗi về frontend public origin.
- [frontend/app/api/auth/google/start/route.ts](../frontend/app/api/auth/google/start/route.ts): redirect lỗi thiếu backend dùng cùng helper.
- Local `frontend/.env` (Git ignored): thêm server-only `FRONTEND_URL` theo ngrok origin hiện tại; không ghi secrets trong docs. [Cấu hình/validation](tech-stack.md#frontend-origin-cho-googleotp-qua-proxy--2026-11-18).

## Payment embedded VNPay - 2026-11-18

VnpayTransactionEntity and VnpayTransactionDocument are separate domain/persistence types with four provider fields, no duplicate ID; the document is embedded in PaymentOrderDocument and has no @Document annotation. PaymentMapper maps the relationship directly. PaymentRepositoryImpl, AdminTransactionIndexConfig, migration and tests use the embedded schema. PaymentStorageMigrationRunner/Usecase/IPaymentStorageMigrationRepository/PaymentStorageMigrationRepositoryImpl provide Java-only conversion from flat and intermediate split storage. [All changed files and symbols](payment-storage-refactor-report.md).

## Inventory migration Java — 2026-11-14

Thêm domain entities AuthMigrationUserEntity/AuthMigrationChangeEntity, port IAuthMigrationRepository.findUsers/dropLegacyIndexes/apply, AuthMigrationRepositoryImpl, AuthMigrationUsecase.migrate và AuthMigrationRunner.run. Thêm AuthMigrationUsecaseTest (14 cases), AuthMigrationRepositoryImplTest (5), AuthMigrationRunnerTest (3); cập nhật AuthIndexConfigTest. Xóa hai script JS/CJS, không còn source JS trong backend. [Danh sách từng file và link](auth-java-migration-implementation-report.md).

## Callback Google dưới /auth — 2026-11-14

Route Google callback đổi thành GET `/auth/login/oauth2/code/google`, xử lý bởi OAuth filter trong SecurityConfig thay endpoint mặc định cũ. Bổ sung [JwtAuthenticationFilterTest](../backend/src/test/java/com/wedu/exam_creation/security/infrastructure/filter/JwtAuthenticationFilterTest.java): callback mới không cần JWT, callback cũ và đường dẫn liền kề không bypass. SecurityConfigTest đọc redirect template trong application.yml và kiểm request tới Google/callback matching. [Inventory từng file](google-auth-implementation-report.md#callback-google-dưới-auth--2026-11-14).

## Email trực tiếp và MIXED — 2026-11-13

Bỏ UserDocument.emailKey và findByGoogleSubject. Common util EmailNormalizer.normalize/isCanonical dùng chung. UserService/UserUsecase.hasGoogleLink(email,subject) chỉ kiểm tra subject sau lookup email; UserRepositoryImpl.linkGoogle(id,subject,loginMethod) ghi liên kết và phương thức cùng lúc. AuthIndexConfig kiểm email canonical/legacy index và unique email index. Các ca email và liên kết Google của đợt đó hiện thuộc `UserRepositoryImplTest`, `UserUsecaseTest` và `AuthIndexConfigTest`; test script Node đã thay bằng JUnit như mục mới ở trên. [Inventory từng file và validation mới](email-login-method-implementation-report.md).

## Inventory Auth OTP/Google — 2026-11-13

Auth bổ sung controller VerificationController; domain VerificationEntity/IVerificationRepository; document VerificationDocument/OtpRateLimitDocument; VerificationMapper/VerificationRepositoryImpl; AuthIndexConfig; usecase VerificationUsecase/VerificationException; request VerifyOtpRequestDTO/GoogleExchangeRequestDTO và response VerificationResponseDTO. AuthController.register/AuthUsecase.register bị bỏ; register thuộc VerificationController/VerificationUsecase.

Frontend thêm verification.entity, IVerificationRepository/VerificationRepositoryImpl/VerificationUsecase, useVerifyEmail, GoogleAuthButton, verify-email/google-error pages, BFF flow.ts, verification GET/verify/resend và google start/callback. Test AuthUsecaseRegisterTest được thay bằng VerificationUsecaseTest; VerificationControllerTest vẫn giữ validation input với contract202. [Danh sách từng file, link và mô tả đầy đủ](google-auth-implementation-report.md#files-thay-đổi).

## Xuất ma trận đề — 2026-11-12

Style bổ sung: [MatrixExportData.ts](../exporter-service/src/routes/exporter/usecase/util/MatrixExportData.ts) khai báo MatrixExportData/MatrixExportRow và prepareMatrixExport/sumCounts/levelTotals/pointsForCount/percentageForCount/formatMatrixNumber. MatrixTableBuilder nhận dữ liệu đã tổng hợp, dựng merge/header/summary; GenerateMatrixWordFileUsecase cấu hình page/font theo mẫu. Harness matrixExport 8 cases đã chạy trong phiên triển khai nhưng không được lưu trong repo hiện tại. Ba backend test classes đã merge qua `ba3f912`; source tính năng đủ trên main `5baf5e1` (đối chiếu 2026-11-13). [Inventory lượt style](matrix-export-implementation-report.md#cập-nhật-style-theo-mẫu).

Inventory application/test/docs và mô tả từng file ở [báo cáo triển khai](matrix-export-implementation-report.md#danh-sách-file); mục harness exporter được đánh dấu là lịch sử, không thuộc checkout hiện tại. Không xóa/rename tracked file của tính năng. Symbols mới: common `ExamMatrixDTO` (MatrixRowDTO, MatrixDetailRowDTO), `UnprocessableEntityException`, `ExportMatrixRequestDTO`; Java `getExamMatrixById`, `exportMatrix`; frontend `ExportMatrixUsecase`, `ExportMatrixPayload`, `/api/exporter/matrix`, `downloadBlob`; Express `MatrixWordPayloadRequestDTO`, `isMatrixWordPayload`, `GenerateMatrixWordFileUsecase`, `buildMatrixTable/buildMatrixDetailsTable`, `exportMatrixAsWord`. Không đổi collection/index/dependency. [API](api-reference.md#xuất-ma-trận-đề--2026-11-12).

## Refund implementation — 2026-11-09

**Đã gỡ khỏi phạm vi KLTN ngày 2026-11-19.** Không còn route, service, job hoặc model runtime của flow này. Dữ liệu lịch sử không bị xóa trên DB thật. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md) ghi nhận phạm vi hiện hành; [báo cáo cũ](refund-implementation-report.md) chỉ là lịch sử triển khai.

## Snapshot hiện tại — 2026-11-06

Đối chiếu source/config tại commit `abcde6e`. Thống kê source hiện tại (không tính node_modules/.next/target): **260 Java files** dưới backend/src/main/java, **262 .ts/.tsx files** của frontend và **9 TypeScript files** exporter-service/src. Danh mục lịch sử bên dưới được giữ để truy vết; source hiện tại và [module map](module-map.md) quyết định symbol đang dùng.

Các mục có ngày cũ là bằng chứng lịch sử của từng lần triển khai; khi mâu thuẫn, dùng snapshot hiện tại và source được dẫn. Không suy ra production hoặc kiểm thử end-to-end đã đạt từ việc có code.

### Inventory payment hiện tại

| File | Nhóm |
| --- | --- |
| [common/exception/ServiceUnavailableException.java](../backend/src/main/java/com/wedu/exam_creation/common/exception/ServiceUnavailableException.java) | Backend payment/entitlement |
| [payment/controller/PaymentController.java](../backend/src/main/java/com/wedu/exam_creation/payment/controller/PaymentController.java) | Backend payment/entitlement |
| [payment/domain/entity/PaymentEmailEntity.java](../backend/src/main/java/com/wedu/exam_creation/payment/domain/entity/PaymentEmailEntity.java) | Backend payment/entitlement |
| [payment/domain/entity/PaymentOrderEntity.java](../backend/src/main/java/com/wedu/exam_creation/payment/domain/entity/PaymentOrderEntity.java) | Backend payment/entitlement |
| [payment/domain/repository/IPaymentRepository.java](../backend/src/main/java/com/wedu/exam_creation/payment/domain/repository/IPaymentRepository.java) | Backend payment/entitlement |
| [payment/dto/PaymentDTO.java](../backend/src/main/java/com/wedu/exam_creation/payment/dto/PaymentDTO.java) | Backend payment/entitlement |
| [payment/infrastructure/document/PaymentEmailDocument.java](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/document/PaymentEmailDocument.java) | Backend payment/entitlement |
| [payment/infrastructure/document/PaymentOrderDocument.java](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/document/PaymentOrderDocument.java) | Backend payment/entitlement |
| [payment/infrastructure/mapper/PaymentMapper.java](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/mapper/PaymentMapper.java) | Backend payment/entitlement |
| [payment/infrastructure/PaymentSchedulingConfig.java](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/PaymentSchedulingConfig.java) | Backend payment/entitlement |
| [payment/infrastructure/repository/PaymentRepositoryImpl.java](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/repository/PaymentRepositoryImpl.java) | Backend payment/entitlement |
| [payment/infrastructure/VnpayGateway.java](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/VnpayGateway.java) | Backend payment/entitlement |
| [payment/infrastructure/VnpayProperties.java](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/VnpayProperties.java) | Backend payment/entitlement |
| [payment/infrastructure/VnpayQueryException.java](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/VnpayQueryException.java) | Backend payment/entitlement |
| [payment/usecase/PaymentJobs.java](../backend/src/main/java/com/wedu/exam_creation/payment/usecase/PaymentJobs.java) | Backend payment/entitlement |
| [payment/usecase/PaymentUsecase.java](../backend/src/main/java/com/wedu/exam_creation/payment/usecase/PaymentUsecase.java) | Backend payment/entitlement |
| [user/domain/entity/PlusEntitlement.java](../backend/src/main/java/com/wedu/exam_creation/user/domain/entity/PlusEntitlement.java) | Backend payment/entitlement |

## Cấu hình giới hạn AI — 2026-11-01

Inventory tính năng gồm 4 file frontend trong commit `476fb98` trên `frontend/feature/ai-management` và 4 docs dưới đây. Commit tài liệu trên main chỉ chứa 4 docs; tại base `11db659`, main chưa chứa frontend `476fb98`. Không đổi backend, contract hoặc schema.

| File | Thay đổi |
| --- | --- |
| [AiManagementPage](<../frontend/app/(site)/admin/ai/page.tsx>) | Nối mở/hủy form, budget/conflict và thông báo lỗi tải trạng thái sau lưu. |
| [AiBudgetForm](../frontend/presentation/components/Admin/AiBudgetForm.tsx) | Summary hạn mức đã lưu, form mở theo thao tác, Lưu cấu hình/Hủy và khóa lưu khi conflict. |
| [AiStatusPanel](../frontend/presentation/components/Admin/AiStatusPanel.tsx) | Hiển thị giới hạn USD/token cùng usage và remaining. |
| [useAiManagement](../frontend/presentation/hooks/Admin/useAiManagement.ts) | Editing/draft, validation riêng, cancel/reset, conflict guard và đóng form sau lưu. |
| [business-flows](business-flows.md#cấu-hình-giới-hạn-ai--2026-11-01) | Luồng cấu hình, lưu/lỗi/conflict và backend áp dụng. |
| [module-map](module-map.md#cấu-hình-giới-hạn-ai--2026-11-01) | Wiring component/hook và tái sử dụng contract hiện có. |
| [current-status](current-status.md#cấu-hình-giới-hạn-ai--2026-11-01) | Implementation, validation và giới hạn kiểm chứng. |
| [source-catalog](source-catalog.md#cấu-hình-giới-hạn-ai--2026-11-01) | Inventory đầy đủ 8 file lượt này. |

## Khu vực ADMIN hai tính năng — 2026-11-01

Inventory lượt này: 19 files frontend và 7 docs, tổng **26 files**. Không bao gồm thay đổi AI/backend đang có từ lượt trước hoặc các thay đổi khác trong working tree. [Validation](current-status.md#khu-vực-admin-hai-tính-năng--2026-11-01), [contract](api-reference.md#khu-vực-admin-hai-tính-năng--2026-11-01).

| File | Thay đổi |
| --- | --- |
| [codex/api-reference.md](<../codex/api-reference.md>) | Type frontend khớp CommonUserResponseDTO, no-store GET; không đổi wire contract. |
| [codex/architecture.md](<../codex/architecture.md>) | Ranh giới hook/component/BFF, cache/mutation và type tách profile. |
| [codex/business-flows.md](<../codex/business-flows.md>) | Luồng login/navigation/search/confirmation/mutation/refresh tài khoản. |
| [codex/current-status.md](<../codex/current-status.md>) | Implementation, validation thực tế, giới hạn client pagination và unknown. |
| [codex/development-decisions.md](<../codex/development-decisions.md>) | Ghi quyết định ADMIN có hai mục, default landing và phạm vi UI tài khoản. |
| [codex/module-map.md](<../codex/module-map.md>) | Wiring trang users, role landing, types/port/adapter hiện có. |
| [codex/source-catalog.md](<../codex/source-catalog.md>) | Inventory đủ 26 files của lượt khu vực ADMIN, có mô tả từng file. |
| [frontend/app/(site)/admin/page.tsx](<../frontend/app/(site)/admin/page.tsx>) | Thêm /admin redirect tới /admin/users. |
| [frontend/app/(site)/admin/users/page.tsx](<../frontend/app/(site)/admin/users/page.tsx>) | Trang tài khoản: danh sách/tìm kiếm/phân trang, thao tác và confirmation dialog. |
| [frontend/app/api/admin/users/route.ts](<../frontend/app/api/admin/users/route.ts>) | Thêm private,no-store cho response danh sách thành công. |
| [frontend/app/api/admin/users/search/route.ts](<../frontend/app/api/admin/users/search/route.ts>) | Thêm private,no-store cho response tìm kiếm thành công. |
| [frontend/app/page.tsx](<../frontend/app/page.tsx>) | Dùng role landing chung, không mount dashboard giáo viên cho ADMIN. |
| [frontend/domain/entities/adminUser.entity.ts](<../frontend/domain/entities/adminUser.entity.ts>) | AdminUserEntity khớp isActive nullable của backend; action types cho UI. |
| [frontend/domain/repositories/IAdminRepository.ts](<../frontend/domain/repositories/IAdminRepository.ts>) | Dùng AdminUserEntity cho return type tài khoản, giữ method/payload. |
| [frontend/infrastructure/repositories/AdminRepositoryImpl.ts](<../frontend/infrastructure/repositories/AdminRepositoryImpl.ts>) | Đồng bộ return type AdminUserEntity, giữ routes/Bearer và payload. |
| [frontend/presentation/components/Admin/AdminUserActionDialog.tsx](<../frontend/presentation/components/Admin/AdminUserActionDialog.tsx>) | Dialog dùng chung xác nhận role/lock/unlock/delete, focus/cancel/pending/error. |
| [frontend/presentation/components/Admin/AdminUserRow.tsx](<../frontend/presentation/components/Admin/AdminUserRow.tsx>) | Row tài khoản, role/status/actions và trạng thái target được bảo vệ. |
| [frontend/presentation/components/layout/Navbar.tsx](<../frontend/presentation/components/layout/Navbar.tsx>) | Menu ADMIN riêng đúng hai mục users/AI; bỏ kế thừa menu giáo viên. |
| [frontend/presentation/hooks/Admin/useAdminUsers.ts](<../frontend/presentation/hooks/Admin/useAdminUsers.ts>) | Query/cache/search/client pagination, role restrictions, mutation confirmation/ref guard và refresh. |
| [frontend/presentation/hooks/Auth/useLogin.ts](<../frontend/presentation/hooks/Auth/useLogin.ts>) | Chọn trang sau login qua getRoleHome, ADMIN về users. |
| [frontend/presentation/hooks/layout/useNavBar.ts](<../frontend/presentation/hooks/layout/useNavBar.ts>) | Ẩn billing cho ADMIN, giữ profile/logout và menu role khác. |
| [frontend/presentation/services/AdminService.ts](<../frontend/presentation/services/AdminService.ts>) | Dùng AdminUserEntity, thêm AbortSignal cho list/search. |
| [frontend/presentation/utils/roleNavigation.ts](<../frontend/presentation/utils/roleNavigation.ts>) | Mapping landing ADMIN/MODERATOR/default dùng chung login/home. |
| [frontend/usecases/admin/LockUserUsecase.ts](<../frontend/usecases/admin/LockUserUsecase.ts>) | Return type AdminUserEntity, không đổi nghiệp vụ. |
| [frontend/usecases/admin/UnlockUserUsecase.ts](<../frontend/usecases/admin/UnlockUserUsecase.ts>) | Return type AdminUserEntity, không đổi nghiệp vụ. |
| [frontend/usecases/admin/UpdateUserRoleUsecase.ts](<../frontend/usecases/admin/UpdateUserRoleUsecase.ts>) | Return type AdminUserEntity, không đổi quyền được BFF chấp nhận. |


## Quản lý usage/budget AI — 2026-11-01

Các lớp test AI hiện cùng tên và package với lớp production tương ứng. Kết quả chuẩn hóa và validation ở [current-status](current-status.md#chuẩn-hóa-test-module-ai--2026-11-21).

Inventory AI đã đối chiếu các commit `66c3c92`, `54462e0`, `9c997a0`: 48 files application/tests/config và 9 docs, tổng 57 files; gồm cả hai file question được đồng bộ import sau khi chuyển package AI. Không bao gồm logs/build artifacts hoặc harness tạm ngoài repository. Các declarations/symbols được thêm nằm trong từng file dưới đây; các snapshot cũ phía sau không bao gồm feature này. [API](api-reference.md#quản-lý-usagebudget-ai--2026-11-01), [validation mới nhất](current-status.md#snapshot-main-sau-merge-ai-và-quản-lý-tài-khoản--2026-11-01).

| File | Thay đổi |
| --- | --- |
| [backend/src/main/java/com/wedu/exam_creation/ai/controller/AiManagementController.java](<../backend/src/main/java/com/wedu/exam_creation/ai/controller/AiManagementController.java>) | Thêm 4 endpoints quản trị usage/status/budget, ROLE_ADMIN và no-store. |
| [backend/src/main/java/com/wedu/exam_creation/ai/domain/entity/AiBudgetEntity.java](<../backend/src/main/java/com/wedu/exam_creation/ai/domain/entity/AiBudgetEntity.java>) | Domain cấu hình budget/quota tháng và revision. |
| [backend/src/main/java/com/wedu/exam_creation/ai/domain/entity/AiDailyUsageEntity.java](<../backend/src/main/java/com/wedu/exam_creation/ai/domain/entity/AiDailyUsageEntity.java>) | Domain kết quả tổng hợp usage theo ngày, gồm unknown requests. |
| [backend/src/main/java/com/wedu/exam_creation/ai/domain/entity/AiUsageEntity.java](<../backend/src/main/java/com/wedu/exam_creation/ai/domain/entity/AiUsageEntity.java>) | Domain từng lần gọi, token, outcome và snapshot giá. |
| [backend/src/main/java/com/wedu/exam_creation/ai/domain/repository/IAiUsageRepository.java](<../backend/src/main/java/com/wedu/exam_creation/ai/domain/repository/IAiUsageRepository.java>) | Port ghi usage, aggregate theo ngày, model list và optimistic budget update. |
| [backend/src/main/java/com/wedu/exam_creation/ai/dto/AiManagementDTO.java](<../backend/src/main/java/com/wedu/exam_creation/ai/dto/AiManagementDTO.java>) | HTTP DTO Budget/DailyUsage/UsageReport/BalanceInfo/Balance/Status; tiền dạng string, IntegerDeserializer không làm tròn quota/revision. |
| [backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/document/AiBudgetDocument.java](<../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/document/AiBudgetDocument.java>) | Collection AiBudget, Decimal128 budget và revision. |
| [backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/document/AiUsageDocument.java](<../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/document/AiUsageDocument.java>) | Collection AiUsage; token/outcome/time/model và Decimal128 giá/chi phí. |
| [backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/mapper/AiUsageMapper.java](<../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/mapper/AiUsageMapper.java>) | MapStruct document ↔ entity của budget và entity → usage document. |
| [backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/repository/AiUsageRepositoryImpl.java](<../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/repository/AiUsageRepositoryImpl.java>) | Mongo aggregation/index, insert/CAS budget, NOT_SUPPORTED độc lập transaction caller. |
| [backend/src/main/java/com/wedu/exam_creation/ai/properties/AiPricingProperties.java](<../backend/src/main/java/com/wedu/exam_creation/ai/properties/AiPricingProperties.java>) | Bind version và map giá USD/triệu token theo model. |
| [backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIQuestionGenerationService.java](<../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIQuestionGenerationService.java>) | Kiểm tra/ghi STARTED trước HTTP; hoàn tất usage trước parse, giữ generation contract. |
| [backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiUsageService.java](<../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiUsageService.java>) | Enforce hạn mức, snapshot giá, tính phí cache/token và xử lý unknown/failure. |
| [backend/src/main/java/com/wedu/exam_creation/ai/usecase/DeepSeekBalanceService.java](<../backend/src/main/java/com/wedu/exam_creation/ai/usecase/DeepSeekBalanceService.java>) | GET balance, validate snapshot, cache/throttle 60 giây và timeout riêng 5 giây. |
| [backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiManagementUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiManagementUsecase.java>) | Report/filter, tháng Việt Nam, ngưỡng, remaining, cấu hình và mapping HTTP DTO. |
| [backend/src/main/java/com/wedu/exam_creation/common/exception/AiAccessException.java](<../backend/src/main/java/com/wedu/exam_creation/common/exception/AiAccessException.java>) | Lỗi AI có machine-readable code và HTTP 429/503. |
| [backend/src/main/java/com/wedu/exam_creation/common/exception/GlobalExceptionHandler.java](<../backend/src/main/java/com/wedu/exam_creation/common/exception/GlobalExceptionHandler.java>) | Thêm handler giữ code/message/status của AiAccessException. |
| [backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecase.java>) | Truyền nguyên lỗi hạn mức/availability, không bọc thành lỗi sinh lại chung. |
| [backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java](<../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java>) | Đồng bộ import AIQuestionGenerationService sang package ai.usecase. |
| [backend/src/main/resources/application.yml](<../backend/src/main/resources/application.yml>) | Thêm bảng giá cao điểm USD cho flash/v4-pro và pricing version; không đổi secrets. |
| [AiManagementControllerTest.java](../backend/src/test/java/com/wedu/exam_creation/ai/controller/AiManagementControllerTest.java) | 11 cases về quyền, no-store, payload thành công, conflict, mã lỗi và từ chối số thập phân. |
| [AiUsageRepositoryImplTest.java](../backend/src/test/java/com/wedu/exam_creation/ai/infrastructure/repository/AiUsageRepositoryImplTest.java) | 8 cases về tạo/đọc/cập nhật ngân sách, conflict, aggregation theo múi giờ, danh sách model và transaction suspension. |
| [AIQuestionGenerationServiceTest.java](../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AIQuestionGenerationServiceTest.java) | 6 cases về giải mã câu hỏi, ghi usage, chặn trước HTTP, phản hồi lỗi/sai định dạng và yêu cầu rỗng. |
| [AiUsageServiceTest.java](../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AiUsageServiceTest.java) | 14 cases về độ chính xác, cache, bảng giá, usage chưa xác định và lỗi khi kiểm tra giới hạn. |
| [backend/src/test/java/com/wedu/exam_creation/ai/usecase/DeepSeekBalanceServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/ai/usecase/DeepSeekBalanceServiceTest.java>) | 2 cases TTL/throttle/stale fallback và failure ban đầu không bịa số dư. |
| [AiManagementUsecaseTest.java](../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AiManagementUsecaseTest.java) | 29 cases về ngày/tháng Việt Nam, ngưỡng 80/100%, số dư, đọc ngân sách và validation. |
| [backend/src/test/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecaseTest.java](<../backend/src/test/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecaseTest.java>) | Thêm 1 case lỗi budget giữ nguyên và không ghi/mất lượt sinh lại; không sửa failure cũ. |
| [backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServicePendingQuestionsTest.java](<../backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServiceTest.java>) | Đồng bộ import AIQuestionGenerationService sang package ai.usecase. |
| [codex/api-reference.md](<../codex/api-reference.md>) | 4 backend + 4 BFF methods, payload DTO, validation và 429/503 codes. |
| [codex/architecture.md](<../codex/architecture.md>) | Cập nhật luồng phân lớp, adapter balance và transaction độc lập. |
| [codex/business-flows.md](<../codex/business-flows.md>) | Luồng admin, guard, tính phí, missing usage và budget revision. |
| [codex/current-status.md](<../codex/current-status.md>) | Ghi implementation, validation thực tế, lỗi cũ và unknown/giới hạn. |
| [codex/database-schema.md](<../codex/database-schema.md>) | Fields/states/Decimal128/indexes/CAS của hai collection mới. |
| [codex/development-decisions.md](<../codex/development-decisions.md>) | Ghi scope đã duyệt, thay DEFERRED chỉ cho usage/dashboard/budget/cost. |
| [codex/module-map.md](<../codex/module-map.md>) | Wiring mới, symbols và component/contracts liên quan. |
| [codex/source-catalog.md](<../codex/source-catalog.md>) | Inventory toàn bộ file application/test/config/docs thay đổi, từng file có mô tả. |
| [codex/tech-stack.md](<../codex/tech-stack.md>) | Config bảng giá/version/timeout balance và yêu cầu quyền index; không thêm dependency. |
| [frontend/app/(site)/admin/ai/page.tsx](<../frontend/app/(site)/admin/ai/page.tsx>) | Trang report/filter/metrics/3 chart/status/config; render dữ liệu từ hook. |
| [frontend/app/(site)/admin/layout.tsx](<../frontend/app/(site)/admin/layout.tsx>) | ROLE_ADMIN UI guard, navigation và layout responsive. |
| [frontend/app/api/admin/ai/budget/route.ts](<../frontend/app/api/admin/ai/budget/route.ts>) | GET/PUT budget BFF mỏng dùng chung handler. |
| [frontend/app/api/admin/ai/handler.ts](<../frontend/app/api/admin/ai/handler.ts>) | Cookie forwarding, validation, no-store và lỗi an toàn cho quản trị AI. |
| [frontend/app/api/admin/ai/status/route.ts](<../frontend/app/api/admin/ai/status/route.ts>) | GET status BFF. |
| [frontend/app/api/admin/ai/usage/route.ts](<../frontend/app/api/admin/ai/usage/route.ts>) | GET usage BFF. |
| [frontend/app/api/exam/generate/[draftId]/route.ts](<../frontend/app/api/exam/generate/[draftId]/route.ts>) | Giữ code lỗi AI và response status từ backend. |
| [frontend/app/api/moderator/questions/[id]/[action]/route.ts](<../frontend/app/api/moderator/questions/[id]/[action]/route.ts>) | Giữ code/message/status lỗi AI 429/503. |
| [frontend/domain/entities/aiManagement.entity.ts](<../frontend/domain/entities/aiManagement.entity.ts>) | Types budget/report/status/balance/filter và draft form. |
| [frontend/domain/repositories/IAiManagementRepository.ts](<../frontend/domain/repositories/IAiManagementRepository.ts>) | Port frontend cho 4 thao tác quản trị. |
| [frontend/infrastructure/repositories/AiManagementRepositoryImpl.ts](<../frontend/infrastructure/repositories/AiManagementRepositoryImpl.ts>) | Axios adapter tới backend, Bearer forwarding. |
| [frontend/presentation/components/Admin/AiBudgetForm.tsx](<../frontend/presentation/components/Admin/AiBudgetForm.tsx>) | Form nullable limits, trạng thái pending/error và explicit reload. |
| [frontend/presentation/components/Admin/AiMetricCard.tsx](<../frontend/presentation/components/Admin/AiMetricCard.tsx>) | Card số liệu dùng lại. |
| [frontend/presentation/components/Admin/AiStatusPanel.tsx](<../frontend/presentation/components/Admin/AiStatusPanel.tsx>) | Ngưỡng/progress/remaining, unknown usage và stale platform balance. |
| [frontend/presentation/components/Admin/AiUsageChart.tsx](<../frontend/presentation/components/Admin/AiUsageChart.tsx>) | SVG chart dùng lại, tooltip và bảng dữ liệu accessible. |
| [frontend/presentation/components/layout/Navbar.tsx](<../frontend/presentation/components/layout/Navbar.tsx>) | Thêm Quản lý AI chỉ cho admin, navigation admin hiển thị trên mobile. |
| [frontend/presentation/hooks/Admin/useAiManagement.ts](<../frontend/presentation/hooks/Admin/useAiManagement.ts>) | Query/user-scoped cache, filter/form/revision, save/ref chống submit lặp và reload conflict. |
| [frontend/presentation/services/AiManagementService.ts](<../frontend/presentation/services/AiManagementService.ts>) | Client HTTP service tới BFF, AbortSignal cho GET. |
| [frontend/presentation/utils/aiManagement.ts](<../frontend/presentation/utils/aiManagement.ts>) | Format số/USD/timestamp Việt Nam dùng chung. |
| [frontend/usecases/admin/AiManagementUsecase.ts](<../frontend/usecases/admin/AiManagementUsecase.ts>) | Frontend usecase điều phối port quản trị AI. |


## Kiểm duyệt câu hỏi AI — 2026-10-31

Inventory **52 file** application/tests/docs thay đổi hoặc thêm; không đổi config/dependency/exporter. Không xóa/rename file. Application/tests đã commit và push: backend 85269d8, 89553d9; tests e938083; frontend 835576c. Đã merge vào main tại d3ad7a3 qua PR #123–125. Tám file docs được chuẩn bị trong commit đồng bộ context này. Harness JSDOM và log validation chỉ nằm trong thư mục tạm, không thuộc source repository.

Symbols/contracts mới: ReviewPendingQuestionUsecase.approve/reject (backend), ReviewPendingQuestionDTO, RejectPendingQuestionResponseDTO, QuestionReviewStateDTO; QuestionService.commitPendingReview/updatePendingContent overload có revision; IQuestionRepository.updatePendingState; QuestionReviewService.state/states/saveCandidate/delete; QuestionReviewUsecase.states/saveCandidate/delete; IQuestionReviewRepository.findByIds/ensureExists/update/delete; QuestionReviewMapper.toDTO/toSnapshot. Frontend QuestionReviewAction/Input/Result, reviewPendingQuestion trên port/adapter/service, ReviewPendingQuestionUsecase.execute và POST /api/moderator/questions/[id]/[action]. [Contract](api-reference.md#kiểm-duyệt-câu-hỏi-ai--2026-10-31), [validation](current-status.md#kiểm-duyệt-câu-hỏi-ai--2026-10-31).

| File | Thay đổi |
| --- | --- |
| [backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIQuestionGenerationService.java](<../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIQuestionGenerationService.java>) | Ẩn provider exception khỏi log/response; tách helper getStringBuilder dựng đặc tả prompt. |
| [backend/src/main/java/com/wedu/exam_creation/moderator/usecase/QuestionImageReference.java](<../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/QuestionImageReference.java>) | Bỏ comment, không đổi nhận diện S3 key. |
| [frontend/app/api/moderator/question-files/reject/route.ts](<../frontend/app/api/moderator/question-files/reject/route.ts>) | Chuẩn hóa định dạng và tách biến repository; không đổi contract từ chối tệp. |
| [frontend/app/api/moderator/questions/[id]/route.ts](<../frontend/app/api/moderator/questions/[id]/route.ts>) | Chuẩn hóa định dạng route PATCH, giữ contract multipart hiện có. |
| [backend/src/main/java/com/wedu/exam_creation/common/dto/question/response/PendingQuestionDTO.java](<../backend/src/main/java/com/wedu/exam_creation/common/dto/question/response/PendingQuestionDTO.java>) | Thêm bộ đếm, reviewRevision và snapshot mới nhất cho API đọc. |
| [backend/src/main/java/com/wedu/exam_creation/common/dto/question/response/QuestionReviewStateDTO.java](<../backend/src/main/java/com/wedu/exam_creation/common/dto/question/response/QuestionReviewStateDTO.java>) | Common DTO trao đổi count/revision/latest giữa question và questionReview. |
| [backend/src/main/java/com/wedu/exam_creation/moderator/controller/ModeratorController.java](<../backend/src/main/java/com/wedu/exam_creation/moderator/controller/ModeratorController.java>) | Thêm POST approve/reject và inject coordinator kiểm duyệt. |
| [backend/src/main/java/com/wedu/exam_creation/moderator/dto/EditPendingQuestionDTO.java](<../backend/src/main/java/com/wedu/exam_creation/moderator/dto/EditPendingQuestionDTO.java>) | Nhận reviewRevision trong payload editor. |
| [backend/src/main/java/com/wedu/exam_creation/moderator/dto/RejectPendingQuestionResponseDTO.java](<../backend/src/main/java/com/wedu/exam_creation/moderator/dto/RejectPendingQuestionResponseDTO.java>) | Response trạng thái và bộ đếm sau từ chối. |
| [backend/src/main/java/com/wedu/exam_creation/moderator/dto/ReviewPendingQuestionDTO.java](<../backend/src/main/java/com/wedu/exam_creation/moderator/dto/ReviewPendingQuestionDTO.java>) | Request kiểm duyệt chứa updatedAt/reviewRevision. |
| [backend/src/main/java/com/wedu/exam_creation/moderator/usecase/EditPendingQuestionUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/EditPendingQuestionUsecase.java>) | Chọn baseline snapshot mới nhất, kiểm revision, giữ validation/upload ảnh. |
| [backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java>) | Ký ảnh trên DTO snapshot mới nhất, giữ mô tả AI dạng text. |
| [backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecase.java>) | Coordinator approve/reject, dựng yêu cầu/validate AI, transaction ngắn và xử lý conflict. |
| [backend/src/main/java/com/wedu/exam_creation/question/domain/repository/IQuestionRepository.java](<../backend/src/main/java/com/wedu/exam_creation/question/domain/repository/IQuestionRepository.java>) | Port conditional update trạng thái/nội dung câu chờ duyệt. |
| [backend/src/main/java/com/wedu/exam_creation/question/infrastructure/repository/QuestionRepositoryImpl.java](<../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/repository/QuestionRepositoryImpl.java>) | Atomic update status/content/version với guard _id/status/updatedAt. |
| [backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java](<../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java>) | Batch attach review, commit trạng thái và editor transactional cho snapshot. |
| [backend/src/main/java/com/wedu/exam_creation/questionReview/domain/entity/QuestionReviewEntity.java](<../backend/src/main/java/com/wedu/exam_creation/questionReview/domain/entity/QuestionReviewEntity.java>) | Thêm regenerationCount/revision vào domain review. |
| [backend/src/main/java/com/wedu/exam_creation/questionReview/domain/repository/IQuestionReviewRepository.java](<../backend/src/main/java/com/wedu/exam_creation/questionReview/domain/repository/IQuestionReviewRepository.java>) | Port đọc batch, khởi tạo thiếu, update/delete có revision. |
| [backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/QuestionReviewDocument.java](<../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/QuestionReviewDocument.java>) | Persist regenerationCount/revision trong QuestionsReview. |
| [backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/mapper/QuestionReviewMapper.java](<../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/mapper/QuestionReviewMapper.java>) | Map snapshot riêng sang/từ common QuestionDTO. |
| [backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/repository/QuestionReviewRepositoryImpl.java](<../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/repository/QuestionReviewRepositoryImpl.java>) | Mongo read/upsert setOnInsert và update/delete theo revision, hỗ trợ legacy. |
| [backend/src/main/java/com/wedu/exam_creation/questionReview/usecase/QuestionReviewService.java](<../backend/src/main/java/com/wedu/exam_creation/questionReview/usecase/QuestionReviewService.java>) | Facade common DTO cho state/batch/saveCandidate/delete. |
| [backend/src/main/java/com/wedu/exam_creation/questionReview/usecase/QuestionReviewUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/questionReview/usecase/QuestionReviewUsecase.java>) | Quản lý snapshot cuối, count/revision, append/edit/delete và default cũ. |
| [backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorDeleteQuestionFileTest.java](<../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java>) | Bổ sung mock coordinator cho controller có dependency mới. |
| [backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorEditPendingQuestionTest.java](<../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java>) | Bổ sung mock coordinator và xác thực overload editor có revision. |
| [backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorPendingQuestionsTest.java](<../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java>) | Kiểm tra API approve/reject, quyền, no-store và ký ảnh snapshot. |
| [backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorQuestionFileContentTest.java](<../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java>) | Bổ sung mock coordinator, giữ hồi quy nội dung DOCX. |
| [backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorQuestionFileReviewTest.java](<../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java>) | Bổ sung mock coordinator, giữ hồi quy kiểm duyệt tệp. |
| [backend/src/test/java/com/wedu/exam_creation/moderator/usecase/EditPendingQuestionUsecaseTest.java](<../backend/src/test/java/com/wedu/exam_creation/moderator/usecase/EditPendingQuestionUsecaseTest.java>) | Cập nhật guard revision, thêm baseline ảnh/options của snapshot cuối. |
| [backend/src/test/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecaseTest.java](<../backend/src/test/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecaseTest.java>) | Kiểm tra lượt 1–5, duyệt, AI lỗi/sai, stale request, conflict và transaction interception. |
| [backend/src/test/java/com/wedu/exam_creation/question/infrastructure/repository/PendingQuestionUpdateRepositoryTest.java](<../backend/src/test/java/com/wedu/exam_creation/question/infrastructure/repository/PendingQuestionUpdateRepositoryTest.java>) | Bổ sung kiểm tra trạng thái cuối chỉ ghi status/version, timestamp tăng. |
| [backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServicePendingQuestionsTest.java](<../backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServicePendingQuestionsTest.java>) | Bổ sung editor chỉ ghi snapshot, touch version và chặn ghi khi guard thất bại. |
| [QuestionReviewRepositoryImplTest.java](../backend/src/test/java/com/wedu/exam_creation/questionReview/infrastructure/repository/QuestionReviewRepositoryImplTest.java) | Kiểm tra revision legacy, setOnInsert, conditional update/delete và đọc/ghi theo batch. |
| [backend/src/test/java/com/wedu/exam_creation/question/infrastructure/repository/PendingQuestionUpdateRepositoryTest.java](<../backend/src/test/java/com/wedu/exam_creation/question/infrastructure/repository/QuestionRepositoryImplTest.java>) | Bổ sung kiểm tra trạng thái cuối chỉ ghi status/version, timestamp tăng. |
| [backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServicePendingQuestionsTest.java](<../backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServiceTest.java>) | Bổ sung editor chỉ ghi snapshot, touch version và chặn ghi khi guard thất bại. |
| [backend/src/test/java/com/wedu/exam_creation/questionReview/infrastructure/repository/QuestionReviewRepositoryTest.java](<../backend/src/test/java/com/wedu/exam_creation/questionReview/infrastructure/repository/QuestionReviewRepositoryTest.java>) | Kiểm tra query revision legacy, setOnInsert, conditional update/delete. |
| [backend/src/test/java/com/wedu/exam_creation/questionReview/usecase/QuestionReviewUsecaseTest.java](<../backend/src/test/java/com/wedu/exam_creation/questionReview/usecase/QuestionReviewUsecaseTest.java>) | Kiểm tra mapping snapshot, giữ keys/metadata, edit không mất lượt, legacy và conflict. |
| [codex/api-reference.md](<../codex/api-reference.md>) | Đồng bộ POST approve/reject và GET/PATCH mở rộng. |
| [codex/architecture.md](<../codex/architecture.md>) | Ghi service boundaries, transaction, gọi AI và concurrency. |
| [codex/business-flows.md](<../codex/business-flows.md>) | Ghi đầy đủ luồng con người duyệt từng bản và nhánh hết lượt. |
| [codex/current-status.md](<../codex/current-status.md>) | Ghi hành vi, kiểm tra đã chạy, lỗi đã xử lý và giới hạn chưa xác minh. |
| [codex/database-schema.md](<../codex/database-schema.md>) | Ghi fields review mới, legacy defaults và chuyển trạng thái/xóa review. |
| [codex/development-decisions.md](<../codex/development-decisions.md>) | Ghi phạm vi đã duyệt, giới hạn lượt, lưu/xóa review và phạm vi exam giữ nguyên. |
| [codex/module-map.md](<../codex/module-map.md>) | Đồng bộ call graph, methods, DTO và model mới. |
| [codex/source-catalog.md](<../codex/source-catalog.md>) | Inventory toàn bộ file thay đổi và symbols mới trong feature. |
| [frontend/app/(site)/moderator/review/page.tsx](<../frontend/app/(site)/moderator/review/page.tsx>) | Nối trạng thái mutation vào card và mô tả giới hạn lượt. |
| [frontend/app/api/moderator/questions/[id]/[action]/route.ts](<../frontend/app/api/moderator/questions/[id]/[action]/route.ts>) | Dynamic POST approve/reject, validate cookie/action/payload và lỗi an toàn. |
| [frontend/domain/entities/pendingQuestion.entity.ts](<../frontend/domain/entities/pendingQuestion.entity.ts>) | Types count/revision/latest và request/action/result kiểm duyệt. |
| [frontend/domain/repositories/IModeratorRepository.ts](<../frontend/domain/repositories/IModeratorRepository.ts>) | Port reviewPendingQuestion cho approve/reject. |
| [frontend/infrastructure/repositories/ModeratorRepositoryImpl.ts](<../frontend/infrastructure/repositories/ModeratorRepositoryImpl.ts>) | Adapter POST backend kiểm duyệt với access token. |
| [frontend/presentation/components/Moderator/PendingQuestionCard.tsx](<../frontend/presentation/components/Moderator/PendingQuestionCard.tsx>) | Hiển thị bản mới nhất, số lượt, nút trạng thái cuối và editor đúng bản. |
| [frontend/presentation/hooks/Moderator/usePendingQuestionEdit.ts](<../frontend/presentation/hooks/Moderator/usePendingQuestionEdit.ts>) | Giữ và gửi revision cùng phiên bản editor. |
| [frontend/presentation/hooks/Moderator/usePendingQuestions.ts](<../frontend/presentation/hooks/Moderator/usePendingQuestions.ts>) | Mutation thật, chặn gửi lặp, notice/refetch và sửa trang sau xóa. |
| [frontend/presentation/services/ModeratorService.ts](<../frontend/presentation/services/ModeratorService.ts>) | Presentation service POST các route kiểm duyệt Next. |
| [frontend/usecases/moderator/ReviewPendingQuestionUsecase.ts](<../frontend/usecases/moderator/ReviewPendingQuestionUsecase.ts>) | Frontend usecase chuyển thao tác qua moderator repository. |



## Editor câu hỏi, LaTeX và ảnh — 2026-10-29

Inventory toàn bộ file thay đổi trong tính năng editor (không gồm các file tạm validation ngoài repository):

| File backend | Thay đổi |
| --- | --- |
| [PendingQuestionDTO.java](../backend/src/main/java/com/wedu/exam_creation/common/dto/question/response/PendingQuestionDTO.java) | Bổ sung updatedAt trong response để xác định phiên bản editor. |
| [ConflictException.java](../backend/src/main/java/com/wedu/exam_creation/common/exception/ConflictException.java) | Exception cho trạng thái/phiên bản đã đổi. |
| [GlobalExceptionHandler.java](../backend/src/main/java/com/wedu/exam_creation/common/exception/GlobalExceptionHandler.java) | Map ConflictException thành HTTP 409. |
| [ModeratorController.java](../backend/src/main/java/com/wedu/exam_creation/moderator/controller/ModeratorController.java) | PATCH multipart editPendingQuestion, gọi edit usecase riêng. |
| [ModeratorUsecase.java](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java) | GET pending giữ mô tả ảnh, chỉ ký URL cho media keys. |
| [EditPendingQuestionDTO.java](../backend/src/main/java/com/wedu/exam_creation/moderator/dto/EditPendingQuestionDTO.java) | Class Lombok payload updatedAt/question/options. |
| [EditPendingQuestionUsecase.java](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/EditPendingQuestionUsecase.java) | Validate references, lấy key cũ từ DB, upload/cleanup, điều phối conditional update. |
| [QuestionImageReference.java](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/QuestionImageReference.java) | Convention phân biệt media/ key với mô tả AI. |
| [IQuestionRepository.java](../backend/src/main/java/com/wedu/exam_creation/question/domain/repository/IQuestionRepository.java) | Thêm findById và updatePendingContent nhận entity/scalar. |
| [QuestionDTOMapper.java](../backend/src/main/java/com/wedu/exam_creation/question/dto/mapper/QuestionDTOMapper.java) | Thêm contentDTOToEntity. |
| [QuestionRepositoryImpl.java](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/repository/QuestionRepositoryImpl.java) | Find entity; atomic update question/options/updatedAt theo _id/status/version. |
| [QuestionService.java](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java) | getPendingForEdit và updatePendingContent: DTO tại usecase, chặn non-pending/conflict. |

| File frontend | Thay đổi |
| --- | --- |
| [ReviewPage](../frontend/app/(site)/moderator/review/page.tsx) | Nối onSaved, banner phản ánh edit đã hoạt động. |
| [Next PATCH route](../frontend/app/api/moderator/questions/[id]/route.ts) | Validate cookie/id/payload/file parts, proxy multipart, 204/no-store và lỗi chung. |
| [next.config.ts](../frontend/next.config.ts) | Giới hạn proxy body 65 MiB đồng bộ Spring, tránh cắt multipart nhiều ảnh. |
| [pendingQuestion.entity.ts](../frontend/domain/entities/pendingQuestion.entity.ts) | updatedAt trong entity HTTP. |
| [IModeratorRepository.ts](../frontend/domain/repositories/IModeratorRepository.ts) | Contract editPendingQuestion. |
| [ModeratorRepositoryImpl.ts](../frontend/infrastructure/repositories/ModeratorRepositoryImpl.ts) | PATCH backend, chuyển Bearer phía server. |
| [ModeratorService.ts](../frontend/presentation/services/ModeratorService.ts) | PATCH BFF khi lưu form. |
| [EditPendingQuestionUsecase.ts](../frontend/usecases/moderator/EditPendingQuestionUsecase.ts) | Port call cho PATCH. |
| [usePendingQuestions.ts](../frontend/presentation/hooks/Moderator/usePendingQuestions.ts) | onSaved thông báo/invalidate cache; chỉ approve/regenerate còn preview. |
| [usePendingQuestionEdit.ts](../frontend/presentation/hooks/Moderator/usePendingQuestionEdit.ts) | Draft/ref state, LaTeX/file validation, multipart, mutation/error và blob URL lifecycle. |
| [questionContentEditor.ts](../frontend/presentation/utils/questionContentEditor.ts) | Unique refs, draft, parser, validation LaTeX, serialize và preview content. |
| [PendingQuestionCard.tsx](../frontend/presentation/components/Moderator/PendingQuestionCard.tsx) | Bỏ form sửa mẫu, dùng edit form thật. |
| [PendingQuestionEditForm.tsx](../frontend/presentation/components/Moderator/PendingQuestionEditForm.tsx) | Form dùng hook, Lưu/Hủy/loading/error. |
| [QuestionContentEditor.tsx](../frontend/presentation/components/Moderator/QuestionContentEditor.tsx) | Editor dùng lại: template, input math, mô tả/upload ảnh, chèn ref và preview. |
| [ReferencedContent.tsx](../frontend/presentation/components/Exam/ReferencedContent.tsx) | Renderer dùng chung math/image/description, trust=false. |
| [QuestionContent.tsx](../frontend/presentation/components/Exam/QuestionContent.tsx) | Dùng ReferencedContent, giữ numbering và wrapper. |
| [MultipleChoiceContent.tsx](../frontend/presentation/components/Exam/MultipleChoiceContent.tsx) | Dùng renderer chung, không lặp logic math/image. |

| File test backend | Thay đổi |
| --- | --- |
| [EditPendingQuestionUsecaseTest.java](../backend/src/test/java/com/wedu/exam_creation/moderator/usecase/EditPendingQuestionUsecaseTest.java) | Upload/replace description, refs lặp, giữ key cũ, cleanup/conflict/unknown acknowledgement, namespaces. |
| [ModeratorEditPendingQuestionTest.java](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java) | PATCH multipart thực qua MockMvc, quyền/token/JSON/ID/status. |
| [PendingQuestionUpdateRepositoryTest.java](../backend/src/test/java/com/wedu/exam_creation/question/infrastructure/repository/QuestionRepositoryImplTest.java) | Query guard và giới hạn fields update, kết quả no-match. |
| [QuestionServicePendingQuestionsTest.java](../backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServiceTest.java) | Chặn sửa câu approved và chuyển no-match thành conflict. |
| [ModeratorPendingQuestionsTest.java](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java) | Mô tả không bị ký URL, fixture media key và mock editor dependency. |
| [ModeratorDeleteQuestionFileTest.java](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java) | Mock editor dependency mới của controller. |
| [ModeratorQuestionFileContentTest.java](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java) | Mock editor dependency mới của controller. |
| [ModeratorQuestionFileReviewTest.java](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java) | Mock editor dependency mới của controller. |

| Tài liệu thay đổi | Nội dung |
| --- | --- |
| [development-decisions.md](development-decisions.md) | Phạm vi edit được duyệt, thay mô tả bằng key, giới hạn approve/regenerate. |
| [api-reference.md](api-reference.md) | PATCH multipart, updatedAt, response/error/limits và image semantics. |
| [architecture.md](architecture.md) | Editor/hook/BFF/usecase/repository, DTO boundary và media cleanup. |
| [business-flows.md](business-flows.md) | Luồng sửa/Hủy/Lưu, ảnh cũ/mới, version/conflict. |
| [database-schema.md](database-schema.md) | Không field mới; semantics image description → key, conditional update. |
| [module-map.md](module-map.md) | Wiring, symbols/routes mới và renderer dùng lại. |
| [current-status.md](current-status.md) | Implementation, validation và giới hạn chưa kiểm chứng. |
| [tech-stack.md](tech-stack.md) | Cấu hình giới hạn multipart của Next proxy, không thêm dependency. |
| `codex/source-catalog.md` | Inventory đầy đủ file/symbol của thay đổi này. |

## Giao diện review — 2026-10-27

- [ReviewPage](../frontend/app/(site)/moderator/review/page.tsx): danh sách API thật, tìm kiếm, lọc loại câu, loading/error/retry/empty và phân trang 10 câu.
- [PendingQuestionCard](../frontend/presentation/components/Moderator/PendingQuestionCard.tsx): renderer dùng lại, form sửa thử và ba lựa chọn duyệt/chỉnh sửa/từ chối–regenerate.
- [usePendingQuestions](../frontend/presentation/hooks/Moderator/usePendingQuestions.ts): query, debounce/filter/page/state/thông báo; export `ReviewPreviewAction`. Hook mẫu và fixtures đã xóa.
- [pendingQuestion.entity.ts](../frontend/domain/entities/pendingQuestion.entity.ts): `PendingQuestionEntity`, `PendingQuestionPage`, `PendingQuestionFilters`.
- [Next pending route](../frontend/app/api/moderator/questions/pending/route.ts), [GetPendingQuestionsUsecase](../frontend/usecases/moderator/GetPendingQuestionsUsecase.ts): cookie validation, paging/filter input, proxy/error/no-store; port/adapter/service mở rộng `getPendingQuestions`.
- [PendingQuestionDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/question/response/PendingQuestionDTO.java), [PendingQuestionPageDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/question/response/PendingQuestionPageDTO.java): response liên feature và HTTP.
- Đã xóa `question/domain/entity/QuestionPageEntity.java`: repository chỉ trả danh sách entity và count long; DTO phân trang chỉ tạo ở QuestionService. PendingQuestionPageDTO giữ class Lombok `@Data/@NoArgsConstructor/@AllArgsConstructor`. JSON/phân trang không đổi.
- [QuestionDTOMapper](../backend/src/main/java/com/wedu/exam_creation/question/dto/mapper/QuestionDTOMapper.java): `entityToPendingDTO`, disable builder cho DTO kế thừa. [QuestionService](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java)/[repository](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/repository/QuestionRepositoryImpl.java): `findPending`.
- [ModeratorController](../backend/src/main/java/com/wedu/exam_creation/moderator/controller/ModeratorController.java)/[ModeratorUsecase](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java): `listPendingQuestions`; [ChapterService](../backend/src/main/java/com/wedu/exam_creation/chapter/usecase/ChapterService.java): `getAll` qua repository/mapper hiện có.
- [ModeratorPendingQuestionsTest](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java), [PendingQuestionsRepositoryTest](../backend/src/test/java/com/wedu/exam_creation/question/infrastructure/repository/QuestionRepositoryImplTest.java): auth/input/response và query/count/sort/limit. Ba MVC tests tệp hiện có bổ sung mocks ChapterService/QuestionService theo constructor mới.
- [QuestionServicePendingQuestionsTest](../backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServiceTest.java): mapping entity → DTO và metadata phân trang thuộc usecase; giữ tổng kết quả khi trang yêu cầu rỗng.

Các file còn lại trong thay đổi nối API:

- [IQuestionRepository.java](../backend/src/main/java/com/wedu/exam_creation/question/domain/repository/IQuestionRepository.java): findPending trả List<QuestionEntity>, countPending trả long. Adapter dùng private pendingQuery chung, không map DTO.
- [IModeratorRepository.ts](../frontend/domain/repositories/IModeratorRepository.ts): contract getPendingQuestions.
- [ModeratorRepositoryImpl.ts](../frontend/infrastructure/repositories/ModeratorRepositoryImpl.ts): gọi backend với filters và Bearer phía server.
- [ModeratorService.ts](../frontend/presentation/services/ModeratorService.ts): gọi Next pending API, hỗ trợ AbortSignal.
- [ModeratorDeleteQuestionFileTest.java](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java): thêm mocks hai dependency đọc câu hỏi.
- [ModeratorQuestionFileContentTest.java](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java): thêm mocks hai dependency đọc câu hỏi.
- [ModeratorQuestionFileReviewTest.java](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java): thêm mocks hai dependency đọc câu hỏi.
- Xóa `frontend/presentation/hooks/Moderator/usePendingQuestionPreview.ts`: thay bằng hook query thật; xóa `frontend/presentation/data/pendingQuestionExamples.ts`: bỏ dữ liệu minh họa. Hai file này được tạo ở bước giao diện trước, chưa tracked trong Git.
- [api-reference.md](api-reference.md): endpoint/query/response/quyền và lỗi mới.
- [architecture.md](architecture.md): ranh giới đọc dữ liệu, map DTO và ký ảnh.
- [business-flows.md](business-flows.md): luồng danh sách thật và giới hạn ba thao tác write.
- [current-status.md](current-status.md): mức hoàn thiện, kiểm tra và giới hạn chưa xác minh.
- [development-decisions.md](development-decisions.md): bổ sung phạm vi API đọc đã duyệt.
- [module-map.md](module-map.md): wiring/symbols mới, bỏ hook/fixtures cũ.
- `codex/source-catalog.md` (file này): inventory file/symbol mới và thay đổi/xóa.

Không thay đổi config, dependency, database schema/index; `backend/src/main/resources/application.yml` là thay đổi có sẵn của người dùng.

## Collection câu hỏi cần duyệt — 2026-10-26

questionReview bổ sung 6 model snapshot riêng: domain/entity RegeneratedQuestionEntity, ContentRegeneratedEntity, VariablesRegeneratedEntity; infrastructure/document RegeneratedQuestionDocument, ContentDocument, VariablesDocument. QuestionReviewEntity và QuestionReviewDocument đổi kiểu regeneratedQuestions sang model nội bộ; QuestionReviewMapper bỏ uses QuestionMapper. QuestionReviewService gọi QuestionReviewUsecase; collection hiện tại QuestionsReview. Không import model/mapper từ question.

Bằng chứng: [QuestionReviewDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/QuestionReviewDocument.java), [RegeneratedQuestionEntity](../backend/src/main/java/com/wedu/exam_creation/questionReview/domain/entity/RegeneratedQuestionEntity.java), [RegeneratedQuestionDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/RegeneratedQuestionDocument.java), [QuestionReviewMapper](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/mapper/QuestionReviewMapper.java).

## Trạng thái câu hỏi — 2026-10-26

Symbols cập nhật: QuestionDocument.status và QuestionEntity.status (String); QuestionService.insertFromDocx(List<NewQuestionDTO>) mặc định APPROVED, method private insert(List<NewQuestionDTO>, String) nhận PENDING_REVIEW từ generateExamQuestions. Không thêm QuestionStatus.java. QuestionStatusTest.java đã được xóa theo yêu cầu; không thêm test mới.

Bằng chứng: [QuestionService](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java), [QuestionDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/QuestionDocument.java).

## Symbols kiểm duyệt tệp — 2026-10-25

| Nhóm | Symbols/files bổ sung hoặc mở rộng |
| --- | --- |
| Backend moderator | ModeratorController.approveQuestionFile/rejectQuestionFile; ModeratorUsecase.approveQuestionFile/rejectQuestionFile/reviewKeyParts |
| Backend DTO/adapter | [ApproveQuestionFileResponseDTO](../backend/src/main/java/com/wedu/exam_creation/moderator/dto/ApproveQuestionFileResponseDTO.java), [RejectQuestionFileDTO](../backend/src/main/java/com/wedu/exam_creation/moderator/dto/RejectQuestionFileDTO.java), [StoredDocumentFile](../backend/src/main/java/com/wedu/exam_creation/moderator/infrastructure/StoredDocumentFile.java) implements MultipartFile |
| Storage/mail | S3Service.validateDocumentFile dùng chung updateDocumentFile/approve; MailService.sendQuestionFileRejectionEmail |
| Frontend types/ports | [ApproveQuestionFileResult/RejectQuestionFileInput](../frontend/domain/entities/questionFileReview.entity.ts); IModeratorRepository/ModeratorRepositoryImpl/ModeratorService.approveQuestionFile/rejectQuestionFile |
| Frontend usecases | [ApproveQuestionFileUsecase](../frontend/usecases/moderator/ApproveQuestionFileUsecase.ts), [RejectQuestionFileUsecase](../frontend/usecases/moderator/RejectQuestionFileUsecase.ts) |
| Next routes/helper | [approve POST](../frontend/app/api/moderator/question-files/approve/route.ts), [reject POST](../frontend/app/api/moderator/question-files/reject/route.ts), [reviewError/reviewHeaders](../frontend/app/api/moderator/question-files/reviewError.ts) |
| UI | [useQuestionFileReview](../frontend/presentation/hooks/Moderator/useQuestionFileReview.ts) (ReviewComplete export), [QuestionFileReviewForm](../frontend/presentation/components/Moderator/QuestionFileReviewForm.tsx); QuestionFilePreviewDialog nối review; useQuestionFilePreview thêm localFile; useQuestionFiles thêm handleReviewComplete/previewNeedsCleanup |
| Tests | [ModeratorQuestionFileReviewTest](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java), ca email từ chối (nay thuộc [MailServiceTest](../backend/src/test/java/com/wedu/exam_creation/mail/service/MailServiceTest.java)); existing content/delete tests thêm mock MailService |

[Contracts](api-reference.md#duyệttừ-chối-tệp--2026-10-25), [validation](current-status.md#kiểm-duyệt-tệp-s3--2026-10-25). Không thêm model persistence hoặc đổi parser.


Đối chiếu source working tree 2026-11-06, không lấy generated artifacts hoặc thư mục dependency làm implementation. Chỉ mục này xác nhận file tồn tại, không chứng nhận feature hoàn tất hoặc đã deploy. [Module map](module-map.md), [API reference](api-reference.md), [database schema](database-schema.md), [current status](current-status.md). Chỉ đọc feature cần sửa để giảm context.

## Backend theo feature/layer

### Backend `admin`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `controller` | [AdminController](../backend/src/main/java/com/wedu/exam_creation/admin/controller/AdminController.java) |
| `usecase` | [AdminUsecase](../backend/src/main/java/com/wedu/exam_creation/admin/usecase/AdminUsecase.java) |

### Backend `ai`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `properties` | [DeepSeekProperties](../backend/src/main/java/com/wedu/exam_creation/ai/properties/DeepSeekProperties.java) |
| `usecase` | [AIQuestionGenerationService](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIQuestionGenerationService.java) |

### Backend `auth`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `controller` | [AuthController](../backend/src/main/java/com/wedu/exam_creation/auth/controller/AuthController.java) |
| `dto/mapper` | [AuthDTOMapper](../backend/src/main/java/com/wedu/exam_creation/auth/dto/mapper/AuthDTOMapper.java) |
| `dto/request` | [ChangePasswordRequestDTO](../backend/src/main/java/com/wedu/exam_creation/auth/dto/request/ChangePasswordRequestDTO.java), [ResetPasswordRequestDTO](../backend/src/main/java/com/wedu/exam_creation/auth/dto/request/ResetPasswordRequestDTO.java) |
| `dto/response` | [AuthorizedResponseDTO](../backend/src/main/java/com/wedu/exam_creation/auth/dto/response/AuthorizedResponseDTO.java), [NewAccessTokenResponseDTO](../backend/src/main/java/com/wedu/exam_creation/auth/dto/response/NewAccessTokenResponseDTO.java), [UserResponseDTO](../backend/src/main/java/com/wedu/exam_creation/auth/dto/response/UserResponseDTO.java) |
| `usecase` | [AuthUsecase](../backend/src/main/java/com/wedu/exam_creation/auth/usecase/AuthUsecase.java) |

### Backend `chapter`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `controller` | [ChapterController](../backend/src/main/java/com/wedu/exam_creation/chapter/controller/ChapterController.java) |
| `domain/entity` | [BankStatEntity](../backend/src/main/java/com/wedu/exam_creation/chapter/domain/entity/BankStatEntity.java), [ChapterEntity](../backend/src/main/java/com/wedu/exam_creation/chapter/domain/entity/ChapterEntity.java), [LessonDataEntity](../backend/src/main/java/com/wedu/exam_creation/chapter/domain/entity/LessonDataEntity.java) |
| `domain/repository` | [IChapterRepository](../backend/src/main/java/com/wedu/exam_creation/chapter/domain/repository/IChapterRepository.java) |
| `dto/mapper` | [ChapterDTOMapper](../backend/src/main/java/com/wedu/exam_creation/chapter/dto/mapper/ChapterDTOMapper.java) |
| `infrastructure/document` | [BankStatDocument](../backend/src/main/java/com/wedu/exam_creation/chapter/infrastructure/document/BankStatDocument.java), [ChapterDocument](../backend/src/main/java/com/wedu/exam_creation/chapter/infrastructure/document/ChapterDocument.java), [LessonDataDocument](../backend/src/main/java/com/wedu/exam_creation/chapter/infrastructure/document/LessonDataDocument.java) |
| `infrastructure/mapper` | [ChapterMapper](../backend/src/main/java/com/wedu/exam_creation/chapter/infrastructure/mapper/ChapterMapper.java) |
| `infrastructure/repository` | [ChapterRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/chapter/infrastructure/repository/ChapterRepositoryImpl.java) |
| `usecase` | [ChapterService](../backend/src/main/java/com/wedu/exam_creation/chapter/usecase/ChapterService.java), [ChapterUsecase](../backend/src/main/java/com/wedu/exam_creation/chapter/usecase/ChapterUsecase.java) |

### Backend `common`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `util` | [MatrixAllocation](../backend/src/main/java/com/wedu/exam_creation/common/util/MatrixAllocation.java) |
| `domain/entity` | [MatrixItemEntity](../backend/src/main/java/com/wedu/exam_creation/common/domain/entity/MatrixItemEntity.java), [MatrixDetailItemEntity](../backend/src/main/java/com/wedu/exam_creation/common/domain/entity/MatrixDetailItemEntity.java) |
| `infrastructure/document` | [MatrixItemDocument](../backend/src/main/java/com/wedu/exam_creation/common/infrastructure/document/MatrixItemDocument.java), [MatrixDetailItemDocument](../backend/src/main/java/com/wedu/exam_creation/common/infrastructure/document/MatrixDetailItemDocument.java) |
| `dto/ai/request` | [GenerateQuestionRequestDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/ai/request/GenerateQuestionRequestDTO.java) |
| `dto/ai/response` | [AIListQuestionsResponseDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/ai/response/AIListQuestionsResponseDTO.java), [AIQuestionResponseDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/ai/response/AIQuestionResponseDTO.java) |
| `dto/chapter` | [NewBankStatDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/chapter/NewBankStatDTO.java), [NewChapterDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/chapter/NewChapterDTO.java), [NewLessonDataDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/chapter/NewLessonDataDTO.java) |
| `dto/chapter/response` | [BankStatResponseDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/chapter/response/BankStatResponseDTO.java), [ChapterResponseDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/chapter/response/ChapterResponseDTO.java), [LessonDataResponseDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/chapter/response/LessonDataResponseDTO.java), [SavedChapterResponse](../backend/src/main/java/com/wedu/exam_creation/common/dto/chapter/response/SavedChapterResponse.java) |
| `dto/draft/response` | [ChapterDraftDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/draft/response/ChapterDraftDTO.java), [DraftDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/draft/response/DraftDTO.java), [LessonDraftDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/draft/response/LessonDraftDTO.java), [MatrixDetailItemDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/draft/response/MatrixDetailItemDTO.java), [MatrixItemDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/draft/response/MatrixItemDTO.java) |
| `dto/exam/response` | [ExamDetailDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/exam/response/ExamDetailDTO.java), [ExamGeneratedDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/exam/response/ExamGeneratedDTO.java), [ExamQuestionDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/exam/response/ExamQuestionDTO.java), [ExamQuestionGeneratedDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/exam/response/ExamQuestionGeneratedDTO.java), [QuestionDetailResponseDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/exam/response/QuestionDetailResponseDTO.java) |
| `dto/question` | [NewQuestionDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/question/NewQuestionDTO.java) |
| `dto/question/response` | [ContentDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/question/response/ContentDTO.java), [QuestionDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/question/response/QuestionDTO.java), [VariablesDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/question/response/VariablesDTO.java) |
| `dto/refreshToken/request` | [NewRTRequestDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/refreshToken/request/NewRTRequestDTO.java) |
| `dto/refreshToken/response` | [RTResponseDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/refreshToken/response/RTResponseDTO.java) |
| `dto/token` | [ATPayload](../backend/src/main/java/com/wedu/exam_creation/common/dto/token/ATPayload.java), [RTPayload](../backend/src/main/java/com/wedu/exam_creation/common/dto/token/RTPayload.java) |
| `dto/user/mapper` | [UserCommonDTOMapper](../backend/src/main/java/com/wedu/exam_creation/common/dto/user/mapper/UserCommonDTOMapper.java) |
| `dto/user/request` | [NewUserRequestDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/user/request/NewUserRequestDTO.java), [UserUpdateFields](../backend/src/main/java/com/wedu/exam_creation/common/dto/user/request/UserUpdateFields.java) |
| `dto/user/response` | [CommonUserResponseAllDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/user/response/CommonUserResponseAllDTO.java), [CommonUserResponseDTO](../backend/src/main/java/com/wedu/exam_creation/common/dto/user/response/CommonUserResponseDTO.java) |
| `exception` | [AIGenerationException](../backend/src/main/java/com/wedu/exam_creation/common/exception/AIGenerationException.java), [BadRequestException](../backend/src/main/java/com/wedu/exam_creation/common/exception/BadRequestException.java), [ForbiddenException](../backend/src/main/java/com/wedu/exam_creation/common/exception/ForbiddenException.java), [GlobalExceptionHandler](../backend/src/main/java/com/wedu/exam_creation/common/exception/GlobalExceptionHandler.java), [InternalServerException](../backend/src/main/java/com/wedu/exam_creation/common/exception/InternalServerException.java), [NotFoundException](../backend/src/main/java/com/wedu/exam_creation/common/exception/NotFoundException.java), [UnAuthorizedException](../backend/src/main/java/com/wedu/exam_creation/common/exception/UnAuthorizedException.java) |

### Backend `config`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `` | [AppConfig](../backend/src/main/java/com/wedu/exam_creation/config/AppConfig.java), [JacksonConfig](../backend/src/main/java/com/wedu/exam_creation/config/JacksonConfig.java), [MongoConfig](../backend/src/main/java/com/wedu/exam_creation/config/MongoConfig.java), [S3Config](../backend/src/main/java/com/wedu/exam_creation/config/S3Config.java), [SecurityConfig](../backend/src/main/java/com/wedu/exam_creation/config/SecurityConfig.java) |

### Backend `draft`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `controller` | [DraftController](../backend/src/main/java/com/wedu/exam_creation/draft/controller/DraftController.java) |
| `domain/entity` | [ChapterDraftEntity](../backend/src/main/java/com/wedu/exam_creation/draft/domain/entity/ChapterDraftEntity.java), [DraftEntity](../backend/src/main/java/com/wedu/exam_creation/draft/domain/entity/DraftEntity.java), [LessonDraftEntity](../backend/src/main/java/com/wedu/exam_creation/draft/domain/entity/LessonDraftEntity.java) |
| `domain/payload` | [UpdateChaptersPayload](../backend/src/main/java/com/wedu/exam_creation/draft/domain/payload/UpdateChaptersPayload.java), [UpdateLessonsPayload](../backend/src/main/java/com/wedu/exam_creation/draft/domain/payload/UpdateLessonsPayload.java), [UpdateMatrixDetailsPayload](../backend/src/main/java/com/wedu/exam_creation/draft/domain/payload/UpdateMatrixDetailsPayload.java), [UpdateMatrixPayload](../backend/src/main/java/com/wedu/exam_creation/draft/domain/payload/UpdateMatrixPayload.java), [UpdateParam](../backend/src/main/java/com/wedu/exam_creation/draft/domain/payload/UpdateParam.java) |
| `domain/repository` | [IDraftRepository](../backend/src/main/java/com/wedu/exam_creation/draft/domain/repository/IDraftRepository.java) |
| `dto/mapper` | [DraftDTOMapper](../backend/src/main/java/com/wedu/exam_creation/draft/dto/mapper/DraftDTOMapper.java) |
| `dto/request` | [CreateDraftDTO](../backend/src/main/java/com/wedu/exam_creation/draft/dto/request/CreateDraftDTO.java), [UpdateDraftDTO](../backend/src/main/java/com/wedu/exam_creation/draft/dto/request/UpdateDraftDTO.java), [UpdateParamDTO](../backend/src/main/java/com/wedu/exam_creation/draft/dto/request/UpdateParamDTO.java) |
| `infrastructure/document` | [ChapterDraftDocument](../backend/src/main/java/com/wedu/exam_creation/draft/infrastructure/document/ChapterDraftDocument.java), [DraftDocument](../backend/src/main/java/com/wedu/exam_creation/draft/infrastructure/document/DraftDocument.java), [LessonDraftDocument](../backend/src/main/java/com/wedu/exam_creation/draft/infrastructure/document/LessonDraftDocument.java) |
| `infrastructure/mapper` | [DraftMapper](../backend/src/main/java/com/wedu/exam_creation/draft/infrastructure/mapper/DraftMapper.java) |
| `infrastructure/repository` | [DraftRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/draft/infrastructure/repository/DraftRepositoryImpl.java) |
| `usecase` | [DraftService](../backend/src/main/java/com/wedu/exam_creation/draft/usecase/DraftService.java), [DraftUsecase](../backend/src/main/java/com/wedu/exam_creation/draft/usecase/DraftUsecase.java) |
| `usecase/util` | [DraftUtil](../backend/src/main/java/com/wedu/exam_creation/draft/usecase/util/DraftUtil.java) |
| `usecase/util/dto` | [BankPool](../backend/src/main/java/com/wedu/exam_creation/draft/usecase/util/dto/BankPool.java), [Candidate](../backend/src/main/java/com/wedu/exam_creation/draft/usecase/util/dto/Candidate.java), [ComboKey](../backend/src/main/java/com/wedu/exam_creation/draft/usecase/util/dto/ComboKey.java), [RemainderItem](../backend/src/main/java/com/wedu/exam_creation/draft/usecase/util/dto/RemainderItem.java) |

### Backend `exam`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `controller` | [ExamController](../backend/src/main/java/com/wedu/exam_creation/exam/controller/ExamController.java) |
| `domain/entity` | [ChapterExamEntity](../backend/src/main/java/com/wedu/exam_creation/exam/domain/entity/ChapterExamEntity.java), [ExamEntity](../backend/src/main/java/com/wedu/exam_creation/exam/domain/entity/ExamEntity.java), [LessonExamEntity](../backend/src/main/java/com/wedu/exam_creation/exam/domain/entity/LessonExamEntity.java), [QuestionExamEntity](../backend/src/main/java/com/wedu/exam_creation/exam/domain/entity/QuestionExamEntity.java) |
| `domain/repository` | [IExamRepository](../backend/src/main/java/com/wedu/exam_creation/exam/domain/repository/IExamRepository.java) |
| `dto/mapper` | [ExamCommonDraftDTOMapper](../backend/src/main/java/com/wedu/exam_creation/exam/dto/mapper/ExamCommonDraftDTOMapper.java), [ExamResponseDTOMapper](../backend/src/main/java/com/wedu/exam_creation/exam/dto/mapper/ExamResponseDTOMapper.java) |
| `dto/response` | [ExamChapterDTO](../backend/src/main/java/com/wedu/exam_creation/exam/dto/response/ExamChapterDTO.java), [ExamDTO](../backend/src/main/java/com/wedu/exam_creation/exam/dto/response/ExamDTO.java), [ExamGeneratedResponseDTO](../backend/src/main/java/com/wedu/exam_creation/exam/dto/response/ExamGeneratedResponseDTO.java) |
| `infrastructure/document` | [ChapterExamDocument](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/document/ChapterExamDocument.java), [ExamDocument](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/document/ExamDocument.java), [LessonExamDocument](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/document/LessonExamDocument.java), [QuestionExamDocument](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/document/QuestionExamDocument.java) |
| `infrastructure/mapper` | [ExamMapper](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/mapper/ExamMapper.java) |
| `infrastructure/repository` | [ExamRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/repository/ExamRepositoryImpl.java) |
| `usecase` | [ExamService](../backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamService.java), [ExamUsecase](../backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamUsecase.java) |

### Backend `exporter`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `controller` | [ExporterController](../backend/src/main/java/com/wedu/exam_creation/exporter/controller/ExporterController.java) |
| `dto/request` | [ExportRequestDTO](../backend/src/main/java/com/wedu/exam_creation/exporter/dto/request/ExportRequestDTO.java), [ImageCacheData](../backend/src/main/java/com/wedu/exam_creation/exporter/dto/request/ImageCacheData.java), [QuestionData](../backend/src/main/java/com/wedu/exam_creation/exporter/dto/request/QuestionData.java), [QuestionsSortedData](../backend/src/main/java/com/wedu/exam_creation/exporter/dto/request/QuestionsSortedData.java), [WordPayloadRequestDTO](../backend/src/main/java/com/wedu/exam_creation/exporter/dto/request/WordPayloadRequestDTO.java) |
| `usecase` | [ExporterUsecase](../backend/src/main/java/com/wedu/exam_creation/exporter/usecase/ExporterUsecase.java) |

### Backend `importer`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `dto/pandoc` | [ExtractedHeaderResult](../backend/src/main/java/com/wedu/exam_creation/importer/dto/pandoc/ExtractedHeaderResult.java), [HeaderContent](../backend/src/main/java/com/wedu/exam_creation/importer/dto/pandoc/HeaderContent.java), [PandocEleOutput](../backend/src/main/java/com/wedu/exam_creation/importer/dto/pandoc/PandocEleOutput.java) |
| `dto/parsed` | [BankStatDTO](../backend/src/main/java/com/wedu/exam_creation/importer/dto/parsed/BankStatDTO.java), [LessonDataImporterDTO](../backend/src/main/java/com/wedu/exam_creation/importer/dto/parsed/LessonDataImporterDTO.java), [NewChapterImporterDTO](../backend/src/main/java/com/wedu/exam_creation/importer/dto/parsed/NewChapterImporterDTO.java), [NewQuestionImporterDTO](../backend/src/main/java/com/wedu/exam_creation/importer/dto/parsed/NewQuestionImporterDTO.java), [OptionsDataImporterDTO](../backend/src/main/java/com/wedu/exam_creation/importer/dto/parsed/OptionsDataImporterDTO.java), [ParsedDataOutput](../backend/src/main/java/com/wedu/exam_creation/importer/dto/parsed/ParsedDataOutput.java), [QuestionContentImporterDTO](../backend/src/main/java/com/wedu/exam_creation/importer/dto/parsed/QuestionContentImporterDTO.java), [VariablesDTO](../backend/src/main/java/com/wedu/exam_creation/importer/dto/parsed/VariablesDTO.java) |
| `infrastructure/pandoc` | [PandocConverter](../backend/src/main/java/com/wedu/exam_creation/importer/infrastructure/pandoc/PandocConverter.java) |
| `infrastructure/pandoc/helper` | [BulletListExtractor](../backend/src/main/java/com/wedu/exam_creation/importer/infrastructure/pandoc/helper/BulletListExtractor.java), [HeaderExtractor](../backend/src/main/java/com/wedu/exam_creation/importer/infrastructure/pandoc/helper/HeaderExtractor.java), [IsArrayEqual](../backend/src/main/java/com/wedu/exam_creation/importer/infrastructure/pandoc/helper/IsArrayEqual.java), [ParaExtractor](../backend/src/main/java/com/wedu/exam_creation/importer/infrastructure/pandoc/helper/ParaExtractor.java), [TitleExtractor](../backend/src/main/java/com/wedu/exam_creation/importer/infrastructure/pandoc/helper/TitleExtractor.java) |
| `service` | [ImporterService](../backend/src/main/java/com/wedu/exam_creation/importer/service/ImporterService.java) |

### Backend `mail`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `service` | [MailService](../backend/src/main/java/com/wedu/exam_creation/mail/service/MailService.java) |

### Backend `moderator`

Symbols mới cho xóa tệp: `ModeratorController.deleteQuestionFile(String key)` (DELETE), `ModeratorUsecase.deleteQuestionFile(String key)` (validate prefix/segment, gọi storage). [Test](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java) đi qua JWT, method security, usecase và S3Service với S3Client mock.

| Layer / thư mục | Symbols / source |
| --- | --- |
| `controller` | [ModeratorController](../backend/src/main/java/com/wedu/exam_creation/moderator/controller/ModeratorController.java) |
| `usecase` | [ModeratorUsecase](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java) |

### Backend `notification`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `telegram` | [TelegramNotificationService](../backend/src/main/java/com/wedu/exam_creation/notification/telegram/TelegramNotificationService.java) |

### Backend `passwordResetToken`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `domain/entity` | [PasswordResetTokenEntity](../backend/src/main/java/com/wedu/exam_creation/passwordResetToken/domain/entity/PasswordResetTokenEntity.java) |
| `domain/repository` | [IPasswordResetTokenRepository](../backend/src/main/java/com/wedu/exam_creation/passwordResetToken/domain/repository/IPasswordResetTokenRepository.java) |
| `infrastructure/document` | [PasswordResetTokenDocument](../backend/src/main/java/com/wedu/exam_creation/passwordResetToken/infrastructure/document/PasswordResetTokenDocument.java) |
| `infrastructure/mapper` | [PasswordResetTokenMapper](../backend/src/main/java/com/wedu/exam_creation/passwordResetToken/infrastructure/mapper/PasswordResetTokenMapper.java) |
| `infrastructure/repository` | [PasswordResetTokenRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/passwordResetToken/infrastructure/repository/PasswordResetTokenRepositoryImpl.java) |
| `usecase` | [PasswordResetTokenService](../backend/src/main/java/com/wedu/exam_creation/passwordResetToken/usecase/PasswordResetTokenService.java), [PasswordResetTokenUsecase](../backend/src/main/java/com/wedu/exam_creation/passwordResetToken/usecase/PasswordResetTokenUsecase.java) |

### Backend `question`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `domain/entity` | [ContentEntity](../backend/src/main/java/com/wedu/exam_creation/question/domain/entity/ContentEntity.java), [QuestionEntity](../backend/src/main/java/com/wedu/exam_creation/question/domain/entity/QuestionEntity.java), [VariablesEntity](../backend/src/main/java/com/wedu/exam_creation/question/domain/entity/VariablesEntity.java) |
| `domain/repository` | [IQuestionRepository](../backend/src/main/java/com/wedu/exam_creation/question/domain/repository/IQuestionRepository.java) |
| `dto/mapper` | [QuestionDTOMapper](../backend/src/main/java/com/wedu/exam_creation/question/dto/mapper/QuestionDTOMapper.java) |
| `dto/request` | [ExamMatrixDetailDTO](../backend/src/main/java/com/wedu/exam_creation/question/dto/request/ExamMatrixDetailDTO.java) |
| `infrastructure/document` | [ContentDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/ContentDocument.java), [QuestionDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/QuestionDocument.java), [VariablesDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/VariablesDocument.java) |
| `infrastructure/mapper` | [QuestionMapper](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/mapper/QuestionMapper.java) |
| `infrastructure/repository` | [QuestionRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/repository/QuestionRepositoryImpl.java) |
| `usecase` | [QuestionService](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java) |

### Backend `questionReview`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `domain/entity` | [QuestionReviewEntity](../backend/src/main/java/com/wedu/exam_creation/questionReview/domain/entity/QuestionReviewEntity.java) |
| `domain/repository` | [IQuestionReviewRepository](../backend/src/main/java/com/wedu/exam_creation/questionReview/domain/repository/IQuestionReviewRepository.java) |
| `infrastructure/document` | [QuestionReviewDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/QuestionReviewDocument.java) |
| `infrastructure/mapper` | [QuestionReviewMapper](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/mapper/QuestionReviewMapper.java) |
| `infrastructure/repository` | [QuestionReviewRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/repository/QuestionReviewRepositoryImpl.java) |
| `usecase` | [QuestionReviewService](../backend/src/main/java/com/wedu/exam_creation/questionReview/usecase/QuestionReviewService.java) |

Các model snapshot nội bộ:

| Layer | Source |
| --- | --- |
| domain/entity | [RegeneratedQuestionEntity](../backend/src/main/java/com/wedu/exam_creation/questionReview/domain/entity/RegeneratedQuestionEntity.java), [ContentRegeneratedEntity](../backend/src/main/java/com/wedu/exam_creation/questionReview/domain/entity/ContentRegeneratedEntity.java), [VariablesRegeneratedEntity](../backend/src/main/java/com/wedu/exam_creation/questionReview/domain/entity/VariablesRegeneratedEntity.java) |
| infrastructure/document | [RegeneratedQuestionDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/RegeneratedQuestionDocument.java), [ContentDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/ContentDocument.java), [VariablesDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/VariablesDocument.java) |
| usecase | [QuestionReviewUsecase](../backend/src/main/java/com/wedu/exam_creation/questionReview/usecase/QuestionReviewUsecase.java) |

### Backend `refreshToken`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `domain/entity` | [RefreshTokenEntity](../backend/src/main/java/com/wedu/exam_creation/refreshToken/domain/entity/RefreshTokenEntity.java) |
| `domain/repository` | [IRefreshTokenRepository](../backend/src/main/java/com/wedu/exam_creation/refreshToken/domain/repository/IRefreshTokenRepository.java) |
| `dto/mapper` | [RefreshTokenDTOMapper](../backend/src/main/java/com/wedu/exam_creation/refreshToken/dto/mapper/RefreshTokenDTOMapper.java) |
| `infrastructure/document` | [RefreshTokenDocument](../backend/src/main/java/com/wedu/exam_creation/refreshToken/infrastructure/document/RefreshTokenDocument.java) |
| `infrastructure/mapper` | [RefreshTokenMapper](../backend/src/main/java/com/wedu/exam_creation/refreshToken/infrastructure/mapper/RefreshTokenMapper.java) |
| `infrastructure/repository` | [RefreshTokenRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/refreshToken/infrastructure/repository/RefreshTokenRepositoryImpl.java) |
| `usecase` | [RefreshTokenService](../backend/src/main/java/com/wedu/exam_creation/refreshToken/usecase/RefreshTokenService.java) |

### Backend `security`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `constant` | [SecurityConstants](../backend/src/main/java/com/wedu/exam_creation/security/constant/SecurityConstants.java) |
| `dto` | [CookieDataDTO](../backend/src/main/java/com/wedu/exam_creation/security/dto/CookieDataDTO.java) |
| `infrastructure/filter` | [JwtAuthenticationFilter](../backend/src/main/java/com/wedu/exam_creation/security/infrastructure/filter/JwtAuthenticationFilter.java) |
| `infrastructure/handler` | [OAuth2AuthenticationSuccessHandler](../backend/src/main/java/com/wedu/exam_creation/security/infrastructure/handler/OAuth2AuthenticationSuccessHandler.java) |
| `infrastructure/principal` | [CustomUserDetails](../backend/src/main/java/com/wedu/exam_creation/security/infrastructure/principal/CustomUserDetails.java) |
| `infrastructure/provider` | [JwtTokenProvider](../backend/src/main/java/com/wedu/exam_creation/security/infrastructure/provider/JwtTokenProvider.java) |
| `infrastructure/service` | [CustomOAuth2UserService](../backend/src/main/java/com/wedu/exam_creation/security/infrastructure/service/CustomOAuth2UserService.java), [CustomUserDetailsService](../backend/src/main/java/com/wedu/exam_creation/security/infrastructure/service/CustomUserDetailsService.java) |
| `service` | [SecurityService](../backend/src/main/java/com/wedu/exam_creation/security/service/SecurityService.java) |

### Backend `storage`

Cập nhật 2026-10-25: [S3Service.updateDocumentFile](../backend/src/main/java/com/wedu/exam_creation/storage/service/S3Service.java) gọi helper private mới `uploadUniqueDocumentFile(MultipartFile, String folderName, String fileName)`. Helper thử tên chuẩn hóa rồi `(1)`, `(2)`… bằng `PutObjectRequest.ifNoneMatch("*")`; 412 chuyển tên, 409 retry có giới hạn, trả key đã ghi. `uploadMultipartFile` vẫn phục vụ ảnh. [S3ServiceTest](../backend/src/test/java/com/wedu/exam_creation/storage/service/S3ServiceTest.java) bổ sung kiểm tra giữ nội dung cũ, gap hậu tố, upload đồng thời nhiều instance, stream retry và phân biệt lỗi S3.

| Layer / thư mục | Symbols / source |
| --- | --- |
| `controller` | [StorageController](../backend/src/main/java/com/wedu/exam_creation/storage/controller/StorageController.java) |
| `dto/response` | [S3ObjectInfo](../backend/src/main/java/com/wedu/exam_creation/storage/dto/response/S3ObjectInfo.java) |
| `service` | [S3Service](../backend/src/main/java/com/wedu/exam_creation/storage/service/S3Service.java) |

### Backend `user`

| Layer / thư mục | Symbols / source |
| --- | --- |
| `controller` | [UserController](../backend/src/main/java/com/wedu/exam_creation/user/controller/UserController.java) |
| `domain/entity` | [UserEntity](../backend/src/main/java/com/wedu/exam_creation/user/domain/entity/UserEntity.java) |
| `domain/repository` | [IUserRepository](../backend/src/main/java/com/wedu/exam_creation/user/domain/repository/IUserRepository.java) |
| `dto/mapper` | [UserDTOMapper](../backend/src/main/java/com/wedu/exam_creation/user/dto/mapper/UserDTOMapper.java) |
| `dto/request` | [LoginUserRequestDTO](../backend/src/main/java/com/wedu/exam_creation/user/dto/request/LoginUserRequestDTO.java), [RTPayloadRequestDTO](../backend/src/main/java/com/wedu/exam_creation/user/dto/request/RTPayloadRequestDTO.java) |
| `infrastructure/document` | [UserDocument](../backend/src/main/java/com/wedu/exam_creation/user/infrastructure/document/UserDocument.java) |
| `infrastructure/mapper` | [UserMapper](../backend/src/main/java/com/wedu/exam_creation/user/infrastructure/mapper/UserMapper.java) |
| `infrastructure/repository` | [UserRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/user/infrastructure/repository/UserRepositoryImpl.java) |
| `usecase` | [UserService](../backend/src/main/java/com/wedu/exam_creation/user/usecase/UserService.java), [UserUsecase](../backend/src/main/java/com/wedu/exam_creation/user/usecase/UserUsecase.java) |

## Frontend App Router

Handler DELETE nằm cùng [question-files route](../frontend/app/api/moderator/question-files/route.ts). Symbols mới: [DeleteQuestionFileUsecase.execute](../frontend/usecases/moderator/DeleteQuestionFileUsecase.ts), `ModeratorService.deleteQuestionFile`, `IModeratorRepository.deleteQuestionFile`, `ModeratorRepositoryImpl.deleteQuestionFile`. [DeleteQuestionFileDialog](../frontend/presentation/components/Moderator/DeleteQuestionFileDialog.tsx) được dùng bởi trang quản lý files; native dialog quản lý focus bàn phím, Hủy/Escape chỉ đóng khi không đang gửi request.

| Route URL | Page source |
| --- | --- |
| `/auth/forgot-password` | [app/(site)/auth/forgot-password/page.tsx](../frontend/app/(site)/auth/forgot-password/page.tsx) |
| `/auth/login` | [app/(site)/auth/login/page.tsx](../frontend/app/(site)/auth/login/page.tsx) |
| `/auth/register` | [app/(site)/auth/register/page.tsx](../frontend/app/(site)/auth/register/page.tsx) |
| `/auth/reset-password` | [app/(site)/auth/reset-password/page.tsx](../frontend/app/(site)/auth/reset-password/page.tsx) |
| `/exam/[examId]` | [app/(site)/exam/[examId]/page.tsx](../frontend/app/(site)/exam/[examId]/page.tsx) |
| `/exam/all` | [app/(site)/exam/all/page.tsx](../frontend/app/(site)/exam/all/page.tsx) |
| `/generate/[draftId]/[chapterId]` | [app/(site)/generate/[draftId]/[chapterId]/page.tsx](../frontend/app/(site)/generate/[draftId]/[chapterId]/page.tsx) |
| `/generate/[draftId]/chapter` | [app/(site)/generate/[draftId]/chapter/page.tsx](../frontend/app/(site)/generate/[draftId]/chapter/page.tsx) |
| `/generate/[draftId]/details` | [app/(site)/generate/[draftId]/details/page.tsx](../frontend/app/(site)/generate/[draftId]/details/page.tsx) |
| `/generate/[draftId]/matrix` | [app/(site)/generate/[draftId]/matrix/page.tsx](../frontend/app/(site)/generate/[draftId]/matrix/page.tsx) |
| `/generate/[draftId]` | [app/(site)/generate/[draftId]/page.tsx](../frontend/app/(site)/generate/[draftId]/page.tsx) |
| `/generate/new` | [app/(site)/generate/new/page.tsx](../frontend/app/(site)/generate/new/page.tsx) |
| `/generate` | [app/(site)/generate/page.tsx](../frontend/app/(site)/generate/page.tsx) |
| `/landing-page` | [app/(site)/landing-page/page.tsx](../frontend/app/(site)/landing-page/page.tsx) |
| `/me/bill` | [app/(site)/me/bill/page.tsx](../frontend/app/(site)/me/bill/page.tsx) |
| `/me` | [app/(site)/me/page.tsx](../frontend/app/(site)/me/page.tsx) |
| `/moderator` | [app/(site)/moderator/page.tsx](../frontend/app/(site)/moderator/page.tsx) |
| `/moderator/question-bank` | [app/(site)/moderator/question-bank/page.tsx](../frontend/app/(site)/moderator/question-bank/page.tsx) |
| `/moderator/question-files` | [app/(site)/moderator/question-files/page.tsx](../frontend/app/(site)/moderator/question-files/page.tsx) |
| `/moderator/review` | [app/(site)/moderator/review/page.tsx](../frontend/app/(site)/moderator/review/page.tsx) |
| `/upload` | [app/(site)/upload/page.tsx](../frontend/app/(site)/upload/page.tsx) |
| `/` | [app/page.tsx](../frontend/app/page.tsx) |

Layouts/entry points: [root layout](../frontend/app/layout.tsx), [moderator layout](../frontend/app/(site)/moderator/layout.tsx), [proxy](../frontend/proxy.ts), [QueryProvider](../frontend/provider/QueryProvider.tsx). Review/question-bank moderator pages là placeholders; question-files có list/download. Handlers đầy đủ ở API reference.

### Frontend `domain`

| Thư mục | Files / symbols |
| --- | --- |
| `entities` | [auth.entity](../frontend/domain/entities/auth.entity.ts), [chapter.entity](../frontend/domain/entities/chapter.entity.ts), [draft.entity](../frontend/domain/entities/draft.entity.ts), [exam.entity](../frontend/domain/entities/exam.entity.ts), [generateExam.entity](../frontend/domain/entities/generateExam.entity.ts), [question.entity](../frontend/domain/entities/question.entity.ts), [questionFile.entity](../frontend/domain/entities/questionFile.entity.ts), [user.entity](../frontend/domain/entities/user.entity.ts) |
| `repositories` | [IAdminRepository](../frontend/domain/repositories/IAdminRepository.ts), [IAuthRepository](../frontend/domain/repositories/IAuthRepository.ts), [IChapterRepository](../frontend/domain/repositories/IChapterRepository.ts), [IDraftRepository](../frontend/domain/repositories/IDraftRepository.ts), [IExamRepository](../frontend/domain/repositories/IExamRepository.ts), [IExporterRepository](../frontend/domain/repositories/IExporterRepository.ts), [IModeratorRepository](../frontend/domain/repositories/IModeratorRepository.ts), [IStorageRepository](../frontend/domain/repositories/IStorageRepository.ts), [IUserRepository](../frontend/domain/repositories/IUserRepository.ts) |

### Frontend `usecases`

| Thư mục | Files / symbols |
| --- | --- |
| `admin` | [DeleteUserUsecase](../frontend/usecases/admin/DeleteUserUsecase.ts), [FindUsersUsecase](../frontend/usecases/admin/FindUsersUsecase.ts), [GetAllUsersUsecase](../frontend/usecases/admin/GetAllUsersUsecase.ts), [LockUserUsecase](../frontend/usecases/admin/LockUserUsecase.ts), [UnlockUserUsecase](../frontend/usecases/admin/UnlockUserUsecase.ts), [UpdateUserRoleUsecase](../frontend/usecases/admin/UpdateUserRoleUsecase.ts) |
| `auth` | [ChangePasswordUsecase](../frontend/usecases/auth/ChangePasswordUsecase.ts), [ForgotPasswordUsecase](../frontend/usecases/auth/ForgotPasswordUsecase.ts), [LoginUsecase](../frontend/usecases/auth/LoginUsecase.ts), [LogoutUsecase](../frontend/usecases/auth/LogoutUsecase.ts), [RegisterUsecase](../frontend/usecases/auth/RegisterUsecase.ts), [ResetPasswordUsecase](../frontend/usecases/auth/ResetPasswordUsecase.ts) |
| `chapter` | [GetAllChaptersUsecase](../frontend/usecases/chapter/GetAllChaptersUsecase.ts) |
| `draft` | [CreateDraftUsecase](../frontend/usecases/draft/CreateDraftUsecase.ts), [DeleteDraftUsecase](../frontend/usecases/draft/DeleteDraftUsecase.ts), [GenerateMatrixDetailsUsecase](../frontend/usecases/draft/GenerateMatrixDetailsUsecase.ts), [GenerateMatrixUsecase](../frontend/usecases/draft/GenerateMatrixUsecase.ts), [GetAllUserDraftUsecase](../frontend/usecases/draft/GetAllUserDraftUsecase.ts), [GetDraftUsecase](../frontend/usecases/draft/GetDraftUsecase.ts), [GetRecentDraftUsecase](../frontend/usecases/draft/GetRecentDraftUsecase.ts), [UpdateChaptersDraftUsecase](../frontend/usecases/draft/UpdateChaptersDraftUsecase.ts), [UpdateLessonsDraftUsecase](../frontend/usecases/draft/UpdateLessonsDraftUsecase.ts) |
| `exam` | [DeleteExamUsecase](../frontend/usecases/exam/DeleteExamUsecase.ts), [GenerateExamUsecase](../frontend/usecases/exam/GenerateExamUsecase.ts), [GetAllExamsUsecase](../frontend/usecases/exam/GetAllExamsUsecase.ts), [GetExamByIdUsecase](../frontend/usecases/exam/GetExamByIdUsecase.ts), [GetRecentExamUsecase](../frontend/usecases/exam/GetRecentExamUsecase.ts) |
| `exporter` | [ExportExamUsecase](../frontend/usecases/exporter/ExportExamUsecase.ts) |
| `moderator` | [GetQuestionFilesUsecase](../frontend/usecases/moderator/GetQuestionFilesUsecase.ts), [ParseUsecase](../frontend/usecases/moderator/ParseUsecase.ts) |
| `storage` | [UploadAvatarUsecase](../frontend/usecases/storage/UploadAvatarUsecase.ts), [UploadFileToQuestionBankUsecase](../frontend/usecases/storage/UploadFileToQuestionBankUsecase.ts) |
| `user` | [GetMeUsecase](../frontend/usecases/user/GetMeUsecase.ts), [UpdateAvatarUsecase](../frontend/usecases/user/UpdateAvatarUsecase.ts), [UpdateUsernameUsecase](../frontend/usecases/user/UpdateUsernameUsecase.ts) |

### Frontend `infrastructure`

| Thư mục | Files / symbols |
| --- | --- |
| `repositories` | [AdminRepositoryImpl](../frontend/infrastructure/repositories/AdminRepositoryImpl.ts), [AuthRepositoryImpl](../frontend/infrastructure/repositories/AuthRepositoryImpl.ts), [ChapterRepositoryImpl](../frontend/infrastructure/repositories/ChapterRepositoryImpl.ts), [DraftRepositoryImpl](../frontend/infrastructure/repositories/draftRepositoryImpl.ts), [ExamsRepositoryImpl](../frontend/infrastructure/repositories/ExamsRepositoryImpl.ts), [ExporterRepositoryImpl](../frontend/infrastructure/repositories/ExporterRepositoryImpl.ts), [ModeratorRepositoryImpl](../frontend/infrastructure/repositories/ModeratorRepositoryImpl.ts), [StorageRepositoryImpl](../frontend/infrastructure/repositories/StorageRepositoryImpl.ts), [UserRepositoryImpl](../frontend/infrastructure/repositories/userRepositoryImpl.ts) |

### Frontend `presentation`

[QuestionFileRow](../frontend/presentation/components/Moderator/QuestionFileRow.tsx) tách JSX lặp trong danh sách tệp: props `file` (QuestionFileEntity kèm sizeLabel/lastModifiedLabel), `isDeleting`, `onDelete`. Hiển thị thông tin tệp, liên kết tải xuống và nút xóa; được dùng trong `QuestionFilesPage`.

Hook mới [useQuestionFiles](../frontend/presentation/hooks/Moderator/useQuestionFiles.ts), được dùng bởi [QuestionFilesPage](../frontend/app/(site)/moderator/question-files/page.tsx), chứa toàn bộ logic danh sách/xóa. Trả `files` kèm `sizeLabel`/`lastModifiedLabel`, trạng thái query/xóa, lỗi/thông báo/tệp được chọn và các handler `handleRefresh`, `handleDeleteClick`, `handleCancelDelete`, `handleConfirmDelete`. Đây là dữ liệu trình bày nội bộ; không thay QuestionFileEntity hoặc DTO HTTP.

| Thư mục | Files / symbols |
| --- | --- |
| `common` | [icons](../frontend/presentation/common/icons.tsx) |
| `components/Category` | [chapterSelect](../frontend/presentation/components/Category/chapterSelect.tsx), [lessonOptionSelect](../frontend/presentation/components/Category/lessonOptionSelect.tsx), [lessonSelect](../frontend/presentation/components/Category/lessonSelect.tsx) |
| `components/common` | [Logo](../frontend/presentation/components/common/Logo.tsx) |
| `components/Draft` | [DraftCard](../frontend/presentation/components/Draft/DraftCard.tsx) |
| `components/Exam` | [EssayContent](../frontend/presentation/components/Exam/EssayContent.tsx), [ExamCard](../frontend/presentation/components/Exam/ExamCard.tsx), [MultipleChoiceContent](../frontend/presentation/components/Exam/MultipleChoiceContent.tsx), [QuestionBlock](../frontend/presentation/components/Exam/QuestionBlock.tsx), [QuestionContent](../frontend/presentation/components/Exam/QuestionContent.tsx), [TrueFalseContent](../frontend/presentation/components/Exam/TrueFalseContent.tsx) |
| `components/Exam/Filter` | [DropDownFilter](../frontend/presentation/components/Exam/Filter/DropDownFilter.tsx), [FilterBar](../frontend/presentation/components/Exam/Filter/FilterBar.tsx) |
| `components/Generate` | [ChapterExamBlock](../frontend/presentation/components/Generate/ChapterExamBlock.tsx), [ExamChapterSelect](../frontend/presentation/components/Generate/ExamChapterSelect.tsx), [ExamLessonSelect](../frontend/presentation/components/Generate/ExamLessonSelect.tsx), [LessonExamBlock](../frontend/presentation/components/Generate/LessonExamBlock.tsx), [MatrixBlock](../frontend/presentation/components/Generate/MatrixBlock.tsx), [MatrixDetailsBlock](../frontend/presentation/components/Generate/MatrixDetailsBlock.tsx) |
| `components/layout` | [Error](../frontend/presentation/components/layout/Error.tsx), [Loader](../frontend/presentation/components/layout/Loader.tsx), [Navbar](../frontend/presentation/components/layout/Navbar.tsx), [NavBarLanding](../frontend/presentation/components/layout/NavBarLanding.tsx), [NavigationBTN](../frontend/presentation/components/layout/NavigationBTN.tsx), [Noti](../frontend/presentation/components/layout/Noti.tsx), [Success](../frontend/presentation/components/layout/Success.tsx) |
| `hooks/Auth` | [useAuth](../frontend/presentation/hooks/Auth/useAuth.ts), [useForgotPassword](../frontend/presentation/hooks/Auth/useForgotPassword.ts), [useLogin](../frontend/presentation/hooks/Auth/useLogin.ts), [useRegister](../frontend/presentation/hooks/Auth/useRegister.ts), [useResetPassword](../frontend/presentation/hooks/Auth/useResetPassword.ts) |
| `hooks/Dashboard` | [useDashboard](../frontend/presentation/hooks/Dashboard/useDashboard.ts) |
| `hooks/Draft` | [useAllDraft](../frontend/presentation/hooks/Draft/useAllDraft.ts) |
| `hooks/Exam` | [useAllExam](../frontend/presentation/hooks/Exam/useAllExam.ts), [useExam](../frontend/presentation/hooks/Exam/useExam.ts), [useExamFilter](../frontend/presentation/hooks/Exam/useExamFilter.ts) |
| `hooks/Generate` | [useChapter](../frontend/presentation/hooks/Generate/useChapter.ts) |
| `hooks/Generate/Child` | [useAlreadyStructure](../frontend/presentation/hooks/Generate/Child/useAlreadyStructure.ts), [useExamStructure](../frontend/presentation/hooks/Generate/Child/useExamStructure.ts), [useMatrix](../frontend/presentation/hooks/Generate/Child/useMatrix.ts), [useMatrixDetails](../frontend/presentation/hooks/Generate/Child/useMatrixDetails.ts), [useSelectChapterPage](../frontend/presentation/hooks/Generate/Child/useSelectChapterPage.ts), [useSelectLessonPage](../frontend/presentation/hooks/Generate/Child/useSelectLessonPage.ts) |
| `hooks/layout` | [useNavBar](../frontend/presentation/hooks/layout/useNavBar.ts) |
| `hooks/Me` | [useChangePassword](../frontend/presentation/hooks/Me/useChangePassword.ts), [useUpdateAvatar](../frontend/presentation/hooks/Me/useUpdateAvatar.ts), [useUpdateUsername](../frontend/presentation/hooks/Me/useUpdateUsername.ts) |
| `hooks/QuestionBank` | [useUploadToQuestionBank](../frontend/presentation/hooks/QuestionBank/useUploadToQuestionBank.ts) |
| `schemas` | [auth.schema](../frontend/presentation/schemas/auth.schema.ts), [draft.schema](../frontend/presentation/schemas/draft.schema.ts), [export.schema](../frontend/presentation/schemas/export.schema.ts), [generate.schema](../frontend/presentation/schemas/generate.schema.ts) |
| `services` | [AdminService](../frontend/presentation/services/AdminService.ts), [AuthService](../frontend/presentation/services/AuthService.ts), [ChapterService](../frontend/presentation/services/ChapterService.ts), [DraftService](../frontend/presentation/services/DraftService.ts), [ExamService](../frontend/presentation/services/ExamService.ts), [ExportService](../frontend/presentation/services/ExportService.ts), [ModeratorService](../frontend/presentation/services/ModeratorService.ts), [StorageService](../frontend/presentation/services/StorageService.ts), [UserService](../frontend/presentation/services/UserService.ts) |
| `utils` | [questionCommandCount](../frontend/presentation/utils/questionCommandCount.ts), [transformExamResToUI](../frontend/presentation/utils/transformExamResToUI.ts), [transformMatrixDetailsToUI](../frontend/presentation/utils/transformMatrixDetailsToUI.ts), [transformMatrixToUI](../frontend/presentation/utils/transformMatrixToUI.ts) |

### Frontend `services`

| Thư mục | Files / symbols |
| --- | --- |
| `.` | [userService](../frontend/services/userService.ts) |

### Frontend `provider`

| Thư mục | Files / symbols |
| --- | --- |
| `.` | [QueryProvider](../frontend/provider/QueryProvider.tsx) |

## Exporter

| Source | Đường dẫn trong src |
| --- | --- |
| [app](../exporter-service/src/app.ts) | `app.ts` |
| [exporterController](../exporter-service/src/routes/exporter/controller/exporterController.ts) | `routes/exporter/controller/exporterController.ts` |
| [MathContext](../exporter-service/src/routes/exporter/dto/request/MathContext.ts) | `routes/exporter/dto/request/MathContext.ts` |
| [WordPayloadRequestDTO](../exporter-service/src/routes/exporter/dto/request/WordPayloadRequestDTO.ts) | `routes/exporter/dto/request/WordPayloadRequestDTO.ts` |
| [exporter.route](../exporter-service/src/routes/exporter/exporter.route.ts) | `routes/exporter/exporter.route.ts` |
| [OptionBuilder](../exporter-service/src/routes/exporter/infrastructure/builder/OptionBuilder.ts) | `routes/exporter/infrastructure/builder/OptionBuilder.ts` |
| [QuestionBuilder](../exporter-service/src/routes/exporter/infrastructure/builder/QuestionBuilder.ts) | `routes/exporter/infrastructure/builder/QuestionBuilder.ts` |
| [latexToOmml](../exporter-service/src/routes/exporter/infrastructure/converter/latexToOmml.ts) | `routes/exporter/infrastructure/converter/latexToOmml.ts` |
| [generateWordFile](../exporter-service/src/routes/exporter/usecase/generateWordFile.ts) | `routes/exporter/usecase/generateWordFile.ts` |

Test TypeScript chạy bằng `npm test` trong exporter-service. [Test DOCX đề thi](../exporter-service/test/exam.test.ts), [test ma trận](../exporter-service/test/matrix.test.ts).

## Backend tests

Test tồn tại không đồng nghĩa pass. Snapshot cũ ghi nhận ModeratorQuestionFilesTest kiểm route /storage/documents; file này không còn trong source hiện tại, không dùng nhận định đó để kết luận tests hiện tại. Validation mới nhất ở đầu current-status.md.

| Package | Test source |
| --- | --- |
| `com/wedu/exam_creation` | [BackendApplicationTests](../backend/src/test/java/com/wedu/exam_creation/BackendApplicationTests.java) |
| `com/wedu/exam_creation/refreshToken/usecase` | [RefreshTokenServiceTest](../backend/src/test/java/com/wedu/exam_creation/refreshToken/usecase/RefreshTokenServiceTest.java) |
| `com/wedu/exam_creation/refreshToken/infrastructure/repository` | [RefreshTokenRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/refreshToken/infrastructure/repository/RefreshTokenRepositoryImplTest.java) |
| `com/wedu/exam_creation/refreshToken/infrastructure/mapper` | [RefreshTokenMapperTest](../backend/src/test/java/com/wedu/exam_creation/refreshToken/infrastructure/mapper/RefreshTokenMapperTest.java) |
| `com/wedu/exam_creation/refreshToken/dto/mapper` | [RefreshTokenDTOMapperTest](../backend/src/test/java/com/wedu/exam_creation/refreshToken/dto/mapper/RefreshTokenDTOMapperTest.java) |
| `com/wedu/exam_creation/questionReview/usecase` | [QuestionReviewServiceTest](../backend/src/test/java/com/wedu/exam_creation/questionReview/usecase/QuestionReviewServiceTest.java), [QuestionReviewUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/questionReview/usecase/QuestionReviewUsecaseTest.java) |
| `com/wedu/exam_creation/questionReview/infrastructure/repository` | [QuestionReviewRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/questionReview/infrastructure/repository/QuestionReviewRepositoryImplTest.java) |
| `com/wedu/exam_creation/questionReview/infrastructure/mapper` | [QuestionReviewMapperTest](../backend/src/test/java/com/wedu/exam_creation/questionReview/infrastructure/mapper/QuestionReviewMapperTest.java) |
| `com/wedu/exam_creation/question/usecase` | [QuestionServiceTest](../backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServiceTest.java) |
| `com/wedu/exam_creation/question/infrastructure/repository` | [QuestionRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/question/infrastructure/repository/QuestionRepositoryImplTest.java) |
| `com/wedu/exam_creation/question/dto/mapper` | [QuestionDTOMapperTest](../backend/src/test/java/com/wedu/exam_creation/question/dto/mapper/QuestionDTOMapperTest.java) |
| `com/wedu/exam_creation/question/infrastructure/mapper` | [QuestionMapperTest](../backend/src/test/java/com/wedu/exam_creation/question/infrastructure/mapper/QuestionMapperTest.java) |
| `com/wedu/exam_creation/payment/controller` | [AdminTransactionControllerTest](../backend/src/test/java/com/wedu/exam_creation/payment/controller/AdminTransactionControllerTest.java), [PaymentControllerTest](../backend/src/test/java/com/wedu/exam_creation/payment/controller/PaymentControllerTest.java) |
| `com/wedu/exam_creation/payment/usecase` | [AdminTransactionUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/payment/usecase/AdminTransactionUsecaseTest.java), [PaymentJobsTest](../backend/src/test/java/com/wedu/exam_creation/payment/usecase/PaymentJobsTest.java), [PaymentStorageMigrationUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/payment/usecase/PaymentStorageMigrationUsecaseTest.java), [PaymentUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/payment/usecase/PaymentUsecaseTest.java) |
| `com/wedu/exam_creation/payment/infrastructure` | [AdminTransactionIndexConfigTest](../backend/src/test/java/com/wedu/exam_creation/payment/infrastructure/AdminTransactionIndexConfigTest.java), [PaymentSchedulingConfigTest](../backend/src/test/java/com/wedu/exam_creation/payment/infrastructure/PaymentSchedulingConfigTest.java), [PaymentStorageMigrationRunnerTest](../backend/src/test/java/com/wedu/exam_creation/payment/infrastructure/PaymentStorageMigrationRunnerTest.java), [VnpayGatewayTest](../backend/src/test/java/com/wedu/exam_creation/payment/infrastructure/VnpayGatewayTest.java), [VnpayPropertiesTest](../backend/src/test/java/com/wedu/exam_creation/payment/infrastructure/VnpayPropertiesTest.java) |
| `com/wedu/exam_creation/payment/infrastructure/repository` | [PaymentRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/payment/infrastructure/repository/PaymentRepositoryImplTest.java), [PaymentStorageMigrationRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/payment/infrastructure/repository/PaymentStorageMigrationRepositoryImplTest.java) |
| `com/wedu/exam_creation/payment/infrastructure/mapper` | [PaymentMapperTest](../backend/src/test/java/com/wedu/exam_creation/payment/infrastructure/mapper/PaymentMapperTest.java) |
| `com/wedu/exam_creation/payment/infrastructure/document` | [PaymentOrderDocumentTest](../backend/src/test/java/com/wedu/exam_creation/payment/infrastructure/document/PaymentOrderDocumentTest.java) |
| `com/wedu/exam_creation/payment/domain/entity` | [PaymentOrderEntityTest](../backend/src/test/java/com/wedu/exam_creation/payment/domain/entity/PaymentOrderEntityTest.java) |
| `com/wedu/exam_creation/payment` | [PaymentMongoIntegrationTest](../backend/src/test/java/com/wedu/exam_creation/payment/PaymentMongoIntegrationTest.java) |
| `com/wedu/exam_creation/user/domain/entity` | [PlusEntitlementTest](../backend/src/test/java/com/wedu/exam_creation/user/domain/entity/PlusEntitlementTest.java) |
| `com/wedu/exam_creation/user/dto/mapper` | [UserDTOMapperTest](../backend/src/test/java/com/wedu/exam_creation/user/dto/mapper/UserDTOMapperTest.java) |
| `com/wedu/exam_creation/user/infrastructure/mapper` | [UserMapperTest](../backend/src/test/java/com/wedu/exam_creation/user/infrastructure/mapper/UserMapperTest.java) |
| `com/wedu/exam_creation/user/infrastructure/repository` | [UserRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/user/infrastructure/repository/UserRepositoryImplTest.java) |
| `com/wedu/exam_creation/passwordResetToken/usecase` | [PasswordResetTokenServiceTest](../backend/src/test/java/com/wedu/exam_creation/passwordResetToken/usecase/PasswordResetTokenServiceTest.java), [PasswordResetTokenUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/passwordResetToken/usecase/PasswordResetTokenUsecaseTest.java) |
| `com/wedu/exam_creation/passwordResetToken/infrastructure/repository` | [PasswordResetTokenRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/passwordResetToken/infrastructure/repository/PasswordResetTokenRepositoryImplTest.java) |
| `com/wedu/exam_creation/passwordResetToken/infrastructure/mapper` | [PasswordResetTokenMapperTest](../backend/src/test/java/com/wedu/exam_creation/passwordResetToken/infrastructure/mapper/PasswordResetTokenMapperTest.java) |
| `com/wedu/exam_creation/moderator/controller` | [ModeratorControllerTest](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java) |
| `com/wedu/exam_creation/moderator/usecase` | [ModeratorUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecaseTest.java), [ReviewPendingQuestionUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecaseTest.java), [EditPendingQuestionUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/moderator/usecase/EditPendingQuestionUsecaseTest.java), [QuestionImageReferenceTest](../backend/src/test/java/com/wedu/exam_creation/moderator/usecase/QuestionImageReferenceTest.java) |
| `com/wedu/exam_creation/moderator/infrastructure` | [StoredDocumentFileTest](../backend/src/test/java/com/wedu/exam_creation/moderator/infrastructure/StoredDocumentFileTest.java) |
| `com/wedu/exam_creation/notification/telegram` | [TelegramNotificationServiceTest](../backend/src/test/java/com/wedu/exam_creation/notification/telegram/TelegramNotificationServiceTest.java) |
| `com/wedu/exam_creation/mail/service` | [MailServiceTest](../backend/src/test/java/com/wedu/exam_creation/mail/service/MailServiceTest.java) |
| `com/wedu/exam_creation/importer/service` | [ImporterServiceTest](../backend/src/test/java/com/wedu/exam_creation/importer/service/ImporterServiceTest.java) |
| `com/wedu/exam_creation/importer/infrastructure/pandoc` | [PandocConverterTest](../backend/src/test/java/com/wedu/exam_creation/importer/infrastructure/pandoc/PandocConverterTest.java) |
| `com/wedu/exam_creation/importer/infrastructure/pandoc/helper` | [BulletListExtractorTest](../backend/src/test/java/com/wedu/exam_creation/importer/infrastructure/pandoc/helper/BulletListExtractorTest.java), [HeaderExtractorTest](../backend/src/test/java/com/wedu/exam_creation/importer/infrastructure/pandoc/helper/HeaderExtractorTest.java), [IsArrayEqualTest](../backend/src/test/java/com/wedu/exam_creation/importer/infrastructure/pandoc/helper/IsArrayEqualTest.java), [ParaExtractorTest](../backend/src/test/java/com/wedu/exam_creation/importer/infrastructure/pandoc/helper/ParaExtractorTest.java), [TitleExtractorTest](../backend/src/test/java/com/wedu/exam_creation/importer/infrastructure/pandoc/helper/TitleExtractorTest.java) |
| `com/wedu/exam_creation/common/exception` | [GlobalExceptionHandlerTest](../backend/src/test/java/com/wedu/exam_creation/common/exception/GlobalExceptionHandlerTest.java) |
| `com/wedu/exam_creation/common/util` | [MatrixAllocationTest](../backend/src/test/java/com/wedu/exam_creation/common/util/MatrixAllocationTest.java), [EmailNormalizerTest](../backend/src/test/java/com/wedu/exam_creation/common/util/EmailNormalizerTest.java) |
| `com/wedu/exam_creation/common/dto/user/mapper` | [UserCommonDTOMapperTest](../backend/src/test/java/com/wedu/exam_creation/common/dto/user/mapper/UserCommonDTOMapperTest.java) |
| `com/wedu/exam_creation/draft/controller` | [DraftControllerTest](../backend/src/test/java/com/wedu/exam_creation/draft/controller/DraftControllerTest.java) |
| `com/wedu/exam_creation/draft/usecase` | [DraftUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/draft/usecase/DraftUsecaseTest.java), [DraftServiceTest](../backend/src/test/java/com/wedu/exam_creation/draft/usecase/DraftServiceTest.java) |
| `com/wedu/exam_creation/draft/usecase/util` | [DraftUtilTest](../backend/src/test/java/com/wedu/exam_creation/draft/usecase/util/DraftUtilTest.java) |
| `com/wedu/exam_creation/draft/dto/mapper` | [DraftDTOMapperTest](../backend/src/test/java/com/wedu/exam_creation/draft/dto/mapper/DraftDTOMapperTest.java) |
| `com/wedu/exam_creation/draft/infrastructure/mapper` | [DraftMapperTest](../backend/src/test/java/com/wedu/exam_creation/draft/infrastructure/mapper/DraftMapperTest.java) |
| `com/wedu/exam_creation/draft/infrastructure/repository` | [DraftRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/draft/infrastructure/repository/DraftRepositoryImplTest.java) |
| `com/wedu/exam_creation/exporter/controller` | [ExporterControllerTest](../backend/src/test/java/com/wedu/exam_creation/exporter/controller/ExporterControllerTest.java) |
| `com/wedu/exam_creation/exporter/usecase` | [ExporterUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/exporter/usecase/ExporterUsecaseTest.java) |
| `com/wedu/exam_creation/auth/controller` | [AuthControllerTest](../backend/src/test/java/com/wedu/exam_creation/auth/controller/AuthControllerTest.java), [VerificationControllerTest](../backend/src/test/java/com/wedu/exam_creation/auth/controller/VerificationControllerTest.java) |
| `com/wedu/exam_creation/auth/domain/entity` | [AuthMigrationChangeEntityTest](../backend/src/test/java/com/wedu/exam_creation/auth/domain/entity/AuthMigrationChangeEntityTest.java), [AuthMigrationUserEntityTest](../backend/src/test/java/com/wedu/exam_creation/auth/domain/entity/AuthMigrationUserEntityTest.java), [VerificationEntityTest](../backend/src/test/java/com/wedu/exam_creation/auth/domain/entity/VerificationEntityTest.java) |
| `com/wedu/exam_creation/auth/dto/mapper` | [AuthDTOMapperTest](../backend/src/test/java/com/wedu/exam_creation/auth/dto/mapper/AuthDTOMapperTest.java) |
| `com/wedu/exam_creation/auth/usecase` | [AuthUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/auth/usecase/AuthUsecaseTest.java), [VerificationUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/auth/usecase/VerificationUsecaseTest.java), [AuthMigrationUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/auth/usecase/AuthMigrationUsecaseTest.java) |
| `com/wedu/exam_creation/auth/infrastructure` | [AuthIndexConfigTest](../backend/src/test/java/com/wedu/exam_creation/auth/infrastructure/AuthIndexConfigTest.java), [AuthMigrationRunnerTest](../backend/src/test/java/com/wedu/exam_creation/auth/infrastructure/AuthMigrationRunnerTest.java) |
| `com/wedu/exam_creation/auth/infrastructure/document` | [VerificationDocumentTest](../backend/src/test/java/com/wedu/exam_creation/auth/infrastructure/document/VerificationDocumentTest.java) |
| `com/wedu/exam_creation/auth/infrastructure/mapper` | [VerificationMapperTest](../backend/src/test/java/com/wedu/exam_creation/auth/infrastructure/mapper/VerificationMapperTest.java) |
| `com/wedu/exam_creation/auth/infrastructure/repository` | [AuthMigrationRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/auth/infrastructure/repository/AuthMigrationRepositoryImplTest.java), [VerificationRepositoryImplTest](../backend/src/test/java/com/wedu/exam_creation/auth/infrastructure/repository/VerificationRepositoryImplTest.java) |
| `com/wedu/exam_creation/config` | [AppConfigTest](../backend/src/test/java/com/wedu/exam_creation/config/AppConfigTest.java), [JacksonConfigTest](../backend/src/test/java/com/wedu/exam_creation/config/JacksonConfigTest.java), [MongoConfigTest](../backend/src/test/java/com/wedu/exam_creation/config/MongoConfigTest.java), [S3ConfigTest](../backend/src/test/java/com/wedu/exam_creation/config/S3ConfigTest.java), [SecurityConfigTest](../backend/src/test/java/com/wedu/exam_creation/config/SecurityConfigTest.java) |
| `com/wedu/exam_creation/security/infrastructure/filter` | [JwtAuthenticationFilterTest](../backend/src/test/java/com/wedu/exam_creation/security/infrastructure/filter/JwtAuthenticationFilterTest.java) |
| `com/wedu/exam_creation/security/infrastructure/provider` | [JwtTokenProviderTest](../backend/src/test/java/com/wedu/exam_creation/security/infrastructure/provider/JwtTokenProviderTest.java) |
| `com/wedu/exam_creation/security/infrastructure/principal` | [CustomUserDetailsTest](../backend/src/test/java/com/wedu/exam_creation/security/infrastructure/principal/CustomUserDetailsTest.java) |
| `com/wedu/exam_creation/security/infrastructure/service` | [CustomOAuth2UserServiceTest](../backend/src/test/java/com/wedu/exam_creation/security/infrastructure/service/CustomOAuth2UserServiceTest.java), [CustomUserDetailsServiceTest](../backend/src/test/java/com/wedu/exam_creation/security/infrastructure/service/CustomUserDetailsServiceTest.java) |
| `com/wedu/exam_creation/security/infrastructure/handler` | [OAuth2AuthenticationSuccessHandlerTest](../backend/src/test/java/com/wedu/exam_creation/security/infrastructure/handler/OAuth2AuthenticationSuccessHandlerTest.java) |
| `com/wedu/exam_creation/security/service` | [SecurityServiceTest](../backend/src/test/java/com/wedu/exam_creation/security/service/SecurityServiceTest.java) |
| `com/wedu/exam_creation/moderator/controller` | `ModeratorQuestionFilesTest` (snapshot cũ; file không còn trong source hiện tại) |
| `com/wedu/exam_creation/storage/controller` | [StorageControllerTest](../backend/src/test/java/com/wedu/exam_creation/storage/controller/StorageControllerTest.java) |
| `com/wedu/exam_creation/storage/service` | [S3ServiceTest](../backend/src/test/java/com/wedu/exam_creation/storage/service/S3ServiceTest.java) |
| `com/wedu/exam_creation/user/controller` | [UserControllerTest](../backend/src/test/java/com/wedu/exam_creation/user/controller/UserControllerTest.java) |
| `com/wedu/exam_creation/user/usecase` | [UserUsecaseTest](../backend/src/test/java/com/wedu/exam_creation/user/usecase/UserUsecaseTest.java), [UserServiceTest](../backend/src/test/java/com/wedu/exam_creation/user/usecase/UserServiceTest.java) |

## Symbols preview DOCX — 2026-10-25

- [QuestionFilePreviewDialog](../frontend/presentation/components/Moderator/QuestionFilePreviewDialog.tsx): native modal, iframe sandbox, Đóng/Tải xuống, Escape và khôi phục focus.
- [useQuestionFilePreview](../frontend/presentation/hooks/Moderator/useQuestionFilePreview.ts): tải binary, import động docx-preview, render, retry, AbortController, bỏ kết quả cũ; export previewDocument chứa CSP. useQuestionFiles thêm previewFile/handlePreviewClick/handleClosePreview; QuestionFileRow thêm onPreview.
- [Next GET content](../frontend/app/api/moderator/question-files/content/route.ts) → [GetQuestionFileContentUsecase.execute](../frontend/usecases/moderator/GetQuestionFileContentUsecase.ts) → IModeratorRepository.getQuestionFileContent / ModeratorRepositoryImpl.getQuestionFileContent. ModeratorService.getQuestionFileContent gọi BFF với signal.
- Backend ModeratorController.getQuestionFileContent → ModeratorUsecase.getQuestionFileContent (dùng chung validateQuestionFileKey với xóa) → S3Service.readDocumentFile → S3Client.getObjectAsBytes. [ModeratorQuestionFileContentTest](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java) có 15 cases.

## Backend preview content symbols — 2026-10-25

[ModeratorController.getQuestionFileContent](../backend/src/main/java/com/wedu/exam_creation/moderator/controller/ModeratorController.java) là GET /moderator/question-files/content, trả ResponseEntity<byte[]>; [ModeratorUsecase.getQuestionFileContent / validateQuestionFileKey](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java) kiểm key/extension và ánh xạ lỗi; [S3Service.readDocumentFile](../backend/src/main/java/com/wedu/exam_creation/storage/service/S3Service.java) đọc binary. [ModeratorQuestionFileContentTest](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java) có 15 cases MVC/security/usecase/storage mock.

## Backend payment symbols — 2026-11-05

Source additions: PaymentController; PaymentDTO.Plan/Order/ReturnConfirmation; PaymentOrderEntity/PaymentEmailEntity; IPaymentRepository; VnpayGateway/VnpayProperties/VnpayQueryException; PaymentSchedulingConfig; PaymentOrderDocument/PaymentEmailDocument; PaymentMapper; PaymentRepositoryImpl; PaymentUsecase/PaymentJobs; PlusEntitlement; ServiceUnavailableException.

Changed symbols: GlobalExceptionHandler.handleServiceUnavailable; CommonUserResponseDTO/CommonUserResponseAllDTO.plusExpiresAt; UserEntity/UserDocument.plusExpiresAt; UserDTOMapper effective accountType; UserRepositoryImpl.grantPlus/updateRole/updatePassword; UserUsecase/UserService.grantPaidPlus; MailService.sendPaymentResultEmail; SecurityConstants public IPN. Auth/storage/user test fixtures include the new nullable DTO field.

New tests: PaymentControllerTest, PaymentJobsTest, PaymentMongoIntegrationTest, PaymentPersistenceTest, PaymentUsecaseTest, PlusEntitlementTest, VnpayGatewayTest and infrastructure/VnpayQueryGatewayTest under [payment tests](../backend/src/test/java/com/wedu/exam_creation/payment/usecase/PaymentUsecaseTest.java). [Module map](module-map.md#backend-payment-module--2026-11-05).

## Frontend payment inventory — 2026-11-06

New files: BillingLayout; PaymentResult; usePayment; PaymentService; frontend PaymentUsecase; IPaymentRepository/PaymentRepositoryImpl; payment.entity.ts(PaymentPlan/PaymentOrder/PaymentReturnParameters); app/api/payment/handler.ts; plan/route.ts; orders/route.ts; orders/[id]/route.ts; orders/[id]/verify/route.ts; orders/[id]/return/route.ts.

Changed files: Bill page; UserEntity.plusExpiresAt; useAuth expiry cache effect; useNavBar teacher navigation; next.config allowedDevOrigins/rewrites; proxy exact public GET IPN. No dependency/lockfile change. Validation uses six temporary harnesses without a tracked test runner. [Hook](../frontend/presentation/hooks/Payment/usePayment.ts), [BFF](../frontend/app/api/payment/handler.ts), [Return route](../frontend/app/api/payment/orders/[id]/return/route.ts). Matching backend payment endpoints are already available in main through PR #131; this frontend commit adds the UI and BFF on that updated base.

## ADMIN transaction lookup — 2026-11-08

Các symbol còn dùng: AdminTransactionController.search, AdminTransactionUsecase.search/date/item, AdminTransactionDTO.Item/Page; frontend AdminTransactionRepositoryImpl/IAdminTransactionRepository/AdminTransactionUsecase/AdminTransactionService.search, useAdminTransactions, TransactionFilters và TransactionTable. Bỏ lookup/Provider/Lookup DTO, TransactionDetail/providerStatus, AdminTransactionException và BFF lookup. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md) có toàn bộ file add/modify/delete cùng mô tả.
