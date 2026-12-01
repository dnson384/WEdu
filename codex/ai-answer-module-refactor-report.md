# Chuyển sinh đáp án về module AI — 2026-11-30

## Kết quả và ranh giới

Trước đây practice/usecase/AnswerGenerationService chứa prompt/provider/HTTP/usage và phụ thuộc PracticeRules/AnswerContentService. Hiện phần này ở ai/usecase/AIAnswerGenerationService, ảnh ở ai/infrastructure/AIImageService và executor ở AIAnswerGenerationConfig. Source/test AI không import module practice.

Luồng:
```text
PracticeSubmissionService.generate
  → map Question sang GenerateAnswerRequestDTO
  → aiAnswerExecutor.submit → AIAnswerGenerationService.generate
      → AIImageService.dataUrl / AiUsageService.begin
      → provider POST /chat/completions / AiUsageService.complete
      → AIAnswerResponseDTO
  → map DTO sang PracticeModels.Answer
  → PracticeRules.validateGeneratedAnswer
  → repository.finishAnswer → grade → finishAttempt
```

AI giữ kiểm response/finish_reason/unanswerable/content bắt buộc và parse typed DTO. Practice giữ kiểm metadata theo loại câu, template/variables và ảnh thuộc snapshot. Key ảnh ngoài snapshot có thể đi qua DTO provider nhưng bị practice từ chối trước lưu/chấm; test tương ứng chuyển trách nhiệm kiểm từ AI service sang PracticeRules/submit boundary.

Request DTO giữ cùng field names/content serialize trước đây. Response DTO giữ choice/statements/accepted/numericValue/tolerance/unit/explanation/content; explanation nullable để giữ parse compatibility, content vẫn bắt buộc. Không thay HTTP API/response frontend, Mongo model/index/schema hoặc FE. Không thay prompt, scoring, active PLUS/owner/version/idempotency, revision/claim, retry/error codes, submit đồng bộ và transaction NOT_SUPPORTED.

Bean aiAnswerExecutor thay practiceAnswerExecutor; vẫn4 luồng/queue16, shutdownNow, chỉ đổi thread prefix thành ai-answer-. Giữ provider connect5s/read30s, Future45s, complete300s, các lease/timeout BFF/FE. PracticeSchedulingConfig chỉ còn scheduler2 luồng; worker không gọi provider. AIImageService vẫn dùng helper kiểm stored key hiện có, không mở rộng refactor storage/moderator hoặc client AI sinh câu hỏi.

## Validation

- Scoped format: `mvn -q "-DspotlessFiles=.*AIAnswerGenerationService.*,.*AIImageService.*,.*AIAnswerGenerationConfig.*,.*GenerateAnswerRequestDTO.*,.*AIAnswerResponseDTO.*,.*PracticeSubmissionService.*,.*PracticeRules.*,.*PracticeSchedulingConfig.*" spotless:apply` đạt; cùng scope `spotless:check` đạt.
- Targeted: `mvn -q clean "-Dtest=AIAnswerGenerationServiceTest,AIImageServiceTest,AIAnswerGenerationConfigTest,PracticeSubmissionServiceTest,PracticeRulesTest,PracticeSchedulingConfigTest,PracticeUsecaseTest,PracticeControllerTest,AnswerReviewUsecaseTest,AnswerReviewControllerTest,BackendApplicationTests" test`: **97/97 pass**. Clean loại class/test ở package cũ; context test khởi tạo thành công với bean/qualifier mới. Không thêm framework/dependency.
- Full: `mvn -q test`: **1569 tests,1562 pass,7 skipped,0 failure/error**. Skipped là PaymentMongoIntegrationTest do không có WEDU_PAYMENT_TEST_MONGO_URI; không disable/xóa test vì lỗi.
- Source boundary: không có import practice trong src/main và src/test module ai; không còn tên class/qualifier cũ trong source runtime/tests.
- `git diff --check`, inventory29 paths/25 files hiện hành, links tài liệu/source, explicit types/encoding và số thứ tự test trong scope: đạt.
- Không đổi FE nên không chạy lại frontend build. Không gọi AI/S3/Atlas thật; validation không chứng nhận provider kết nối/chất lượng đáp án/latency thực tế.
- Không commit/push; các thay đổi trước task được giữ nguyên.

## Files chuyển vị trí

Bốn lần chuyển file (8 paths trước/sau). Các đường dẫn cũ dưới đây đã được bỏ; link trỏ đến file hiện hành.

| Path trước → file hiện hành | Thay đổi |
| --- | --- |
| `backend/src/main/java/com/wedu/exam_creation/practice/usecase/AnswerGenerationService.java` → [backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationService.java](<../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationService.java>) | Chuyển provider/prompt/HTTP/usage/parse sang AI, dùng DTO chung; bỏ dependency PracticeRules/AnswerContentService. |
| `backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeImageService.java` → [backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/AIImageService.java](<../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/AIImageService.java>) | Chuyển/đổi tên phần đọc ảnh S3 → data URL; giữ kiểm key, MIME, dung lượng. |
| `backend/src/test/java/com/wedu/exam_creation/practice/usecase/AnswerGenerationServiceTest.java` → [backend/src/test/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationServiceTest.java>) | Chuyển package/test1–1; tự tạo request DTO không dùng fixture/domain practice; kiểm provider/usage/parse, giữ số001–008. |
| `backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeImageServiceTest.java` → [backend/src/test/java/com/wedu/exam_creation/ai/infrastructure/AIImageServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/ai/infrastructure/AIImageServiceTest.java>) | Chuyển package/test1–1; giữ3 test data URL, key sai, MIME/dung lượng. |

## Files thêm hoặc sửa

10 code/test files và11 docs, ngoài4 file chuyển vị trí bên trên. Tổng cộng29 paths tính cả4 đường dẫn cũ được bỏ.

| File | Thay đổi |
| --- | --- |
| [backend/src/main/java/com/wedu/exam_creation/common/dto/ai/request/GenerateAnswerRequestDTO.java](<../backend/src/main/java/com/wedu/exam_creation/common/dto/ai/request/GenerateAnswerRequestDTO.java>) | Mới: contract nội bộ snapshot câu hỏi {id,type,version,question,options}. |
| [backend/src/main/java/com/wedu/exam_creation/common/dto/ai/response/AIAnswerResponseDTO.java](<../backend/src/main/java/com/wedu/exam_creation/common/dto/ai/response/AIAnswerResponseDTO.java>) | Mới: contract nội bộ đáp án có đầy đủ metadata/explanation/content. |
| [backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/AIAnswerGenerationConfig.java](<../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/AIAnswerGenerationConfig.java>) | Mới: bean aiAnswerExecutor4 luồng/queue16, prefix ai-answer-, shutdownNow. |
| [backend/src/test/java/com/wedu/exam_creation/ai/infrastructure/AIAnswerGenerationConfigTest.java](<../backend/src/test/java/com/wedu/exam_creation/ai/infrastructure/AIAnswerGenerationConfigTest.java>) | Mới: kiểm executor đúng giới hạn, chuyển behavior kiểm pool từ test scheduler cũ. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionService.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionService.java>) | Inject AI service/qualifier mới, map domain → request DTO và response DTO → domain; validate tại practice trước lưu; giữ Future45s và xử lý lỗi. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeRules.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeRules.java>) | Thêm validateGeneratedAnswer: content bắt buộc, delegate validation đáp án và kiểm key ảnh thuộc snapshot. |
| [backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeSchedulingConfig.java](<../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeSchedulingConfig.java>) | Bỏ bean executor tạo đáp án; chỉ còn practiceScheduler cho cleanup/regrade. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionServiceTest.java>) | Mock AI service/DTO/Future mới; giữ19 cases, thêm020 mapping đủ fields và021 từ chối ảnh ngoài snapshot trước lưu điểm. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeRulesTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeRulesTest.java>) | Thêm015–018: ảnh hợp lệ/ảnh ngoài snapshot, metadata sai loại và content thiếu/null. |
| [backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeSchedulingConfigTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeSchedulingConfigTest.java>) | Giữ scheduler test001; kiểm executor đã chuyển sang AIAnswerGenerationConfigTest. |
| [codex/development-decisions.md](<../codex/development-decisions.md>) | Ghi scope refactor module AI đã confirm. |
| [codex/architecture.md](<../codex/architecture.md>) | Ranh giới DTO, provider và validation practice; executor chuyển module. |
| [codex/module-map.md](<../codex/module-map.md>) | Call graph mới và tên bean/test sau chuyển package. |
| [codex/source-catalog.md](<../codex/source-catalog.md>) | Inventory symbols chuyển/xóa/thêm và link sources. |
| [codex/api-reference.md](<../codex/api-reference.md>) | Contract DTO nội bộ; HTTP public không đổi. |
| [codex/business-flows.md](<../codex/business-flows.md>) | Luồng lấy/tạo/validate đáp án qua boundary AI. |
| [codex/tech-stack.md](<../codex/tech-stack.md>) | Bean/prefix mới, giữ limits/timeout và clean class cũ trước test. |
| [codex/current-status.md](<../codex/current-status.md>) | Implementation, validation và giới hạn. |
| [codex/practice-implementation-report.md](<../codex/practice-implementation-report.md>) | Chỉ cập nhật links source đã chuyển và note snapshot lịch sử; giữ nguyên commands/results cũ. |
| [codex/answer-content-implementation-report.md](<../codex/answer-content-implementation-report.md>) | Chỉ cập nhật links source đã chuyển và note snapshot lịch sử; giữ nguyên commands/results cũ. |
| [codex/ai-answer-module-refactor-report.md](<../codex/ai-answer-module-refactor-report.md>) | Báo cáo này: toàn bộ paths chuyển/sửa, behavior và validation. |
