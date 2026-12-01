# Báo cáo triển khai làm đề — 2026-11-29

> Cập nhật link source 2026-11-30 sau khi chuyển sinh đáp án sang module AI. Nội dung/commands/validation bên dưới là snapshot lịch sử; [ranh giới hiện hành](ai-answer-module-refactor-report.md).

## Hành vi trước và sau

Trước: màn xem trước chỉ xem/xuất/xóa đề. Sau: teacher PLUS có thể làm đề đủ ba loại và tất cả câu APPROVED, nộp và nhận điểm dự kiến/chính thức, xem lịch sử; moderator xử lý đáp án riêng. FREE không làm bài, nhưng vẫn xem lịch sử đã có. Câu PENDING_REVIEW/NEEDS_CONSIDERATION/legacy null hoặc câu bị thiếu đều khóa làm bài và có thông báo. Không gọi AI khi chỉ xem đề.

Nộp bài lưu ExamAttempts trước, trả 202; worker tạo QuestionAnswers còn thiếu theo questionId/contentVersion, AI text+ảnh trả đáp án PENDING_REVIEW. Backend đối chiếu: nhiều lựa chọn 3 điểm, đúng sai 4 điểm chia đều từng mệnh đề, trả lời ngắn 3 điểm theo chuỗi chuẩn hóa hoặc giá trị số/sai số/đơn vị. Đủ READY cho tổng điểm dự kiến; đủ APPROVED cho chính thức. Không đủ đáp án thì giữ WAITING_ANSWERS và chưa trả tổng điểm, không biến lỗi AI thành 0 điểm. Moderator sửa/duyệt sẽ được worker áp dụng cho bài chưa OFFICIAL và giữ kết quả trước khi thay đổi. Bài OFFICIAL không tự ghi đè.

Cấu hình mới cố định ba loại, tối thiểu ba câu và allocation ít nhất một câu mỗi loại. Không backfill nháp/đề cũ, không tự sửa luồng sinh thiếu câu. Đề thực tế thiếu loại vẫn xem/xuất được nhưng không làm được.

## Contract và persistence

Hai collection mới: QuestionAnswers (ID ghép câu/version, answer, review/generation state, revision, nguồn/model/thời điểm, lease) và ExamAttempts (UUID, owner/exam ObjectId, submission key/hash, snapshot/câu trả lời, kết quả/history, lease). Không thêm đáp án vào Questions. Snapshot giữ S3 key, URL ảnh được ký lại khi đọc. Xóa đề không xóa bài đã nộp.

Teacher backend: GET /exam/{examId}/practice; POST /exam/{examId}/attempts; GET /exam-attempts; GET /exam-attempts/{attemptId}; POST /exam-attempts/{attemptId}/retry-answers. Moderator: GET /moderator/question-answers; GET/PATCH /moderator/question-answers/{answerId}; POST /moderator/question-answers/{answerId}/approve hoặc /needs-attention. BFF thêm /api/practice trước các path đó. Các API cũ xem/xuất/xóa giữ contract; tạo nháp nay cố định ba loại và từ chối số câu <3.

Prepare: {examId,name,version,questions,reasons}; question: {id,type,version,question,options}, không có đáp án. Submit: {version,idempotencyKey,responses:[{questionId,choice,statements,text}]}; choice từ 0; trả {attemptId}. Edit: {revision,answer}; action review: {revision}. Answer: {choice,statements,accepted,numericValue,tolerance,unit,explanation}. History page: {items,total,page,pageSize=20}. Attempt detail gồm questions/responses/status/result/history/message. Trạng thái điểm: WAITING_ANSWERS/PROVISIONAL/OFFICIAL; review: PENDING_REVIEW/APPROVED/NEEDS_ATTENTION; generation: QUEUED/RUNNING/READY/FAILED/UNKNOWN.

Teacher API có ROLE_TEACHER, owner filter; PLUS kiểm lại từ DB khi submit/retry. Moderator API chỉ ROLE_MODERATOR. Submit giữ snapshot bất biến và idempotency theo user; version thay đổi trả 409. Chỉ lưu câu trả lời lúc nộp, không có autosave/timer/ảnh bài làm/tự luận. Điều hướng hoặc tải lại trang mất bài chưa nộp.

AI dùng DeepSeek hiện cấu hình và usage/budget hiện có. Ảnh đọc từ S3 key media hợp lệ, kiểm MIME và dung lượng; không log ảnh/token/presigned URL. Timeout hữu hạn riêng cho tạo đáp án. Claim hết hạn chuyển UNKNOWN, không tự gửi lại lượt AI chưa rõ kết quả. FAILED có thể được PLUS retry hoặc moderator nhập đáp án. Scheduler có hai luồng, tác vụ Mongo phục hồi sau restart; không giữ transaction DB quanh HTTP. Thời điểm giao dịch thực Mongo/AI/S3 chưa được kiểm thử live.

## Validation

- Backend targeted: `mvn -q "-Dtest=PracticeRulesTest,PracticeUsecaseTest,AnswerReviewUsecaseTest,PracticeJobsTest,AnswerGenerationServiceTest,PracticeImageServiceTest,PracticeRepositoryImplTest,PracticeSchedulingConfigTest,PracticeControllerTest,AnswerReviewControllerTest,DraftUsecaseTest,DraftUtilTest,ExamUsecaseTest,ExamServiceTest,QuestionServiceTest" test` — 181 tests, 0 failure/error, 0 skipped.
- Context test sau bổ sung mock: `mvn -q -Dtest=BackendApplicationTests test` — đạt, không gọi DB/AI thật.
- Backend formatter: `mvn -q "-DspotlessFiles=.*practice.*,.*DraftUsecase.*,.*DraftUtil.*,.*ExamUsecase.*,.*ExamService.*,.*QuestionService.*,.*ExamPracticeSourceDTO.*" spotless:apply` — đạt; context test được format riêng bằng `mvn -q "-DspotlessFiles=.*BackendApplicationTests.*" spotless:apply`.
- Frontend: scoped Prettier --write và scoped ESLint cho các file thuộc task; `npx.cmd --no-install tsc --noEmit --incremental false`; `npm.cmd run build` — đạt. Không thêm test framework.
- `git diff --check`, links trong inventory và số thứ tự test mới — đạt.
- Lần full backend đầu: 1494 tests, 0 failures, 1 error, 7 skipped. Error thuộc BackendApplicationTests do MongoClient mock chưa có boundary cho repository mới. Đã thêm mock IPracticeRepository, không sửa production index hoặc bỏ/disable test.
- Full backend cuối: `mvn -q test` — exit 0; tổng 1494 tests, 1487 đạt, 0 failures/errors, 7 PaymentMongoIntegrationTest skipped vì chưa có WEDU_PAYMENT_TEST_MONGO_URI. Không còn validation failure trong scope hoặc full suite.
- Maven/Prettier lần đầu bị sandbox chặn cache/network; build trong sandbox không tải được Google Fonts. Chạy lại ngoài sandbox đạt. Spotless ban đầu format ngoài scope; các thay đổi formatting đó đã hoàn tác, chỉ giữ file thuộc task. Một assertion BSON trong test mới đã sửa để không dùng JSON codec mặc định cho Instant.
- Chưa thực hiện browser end-to-end, migration DB thật hoặc gọi DeepSeek/S3 thật; chưa đánh giá độ chính xác AI bằng bộ bài Vật lý chuẩn. Mongo mapping round-trip được kiểm bằng MappingMongoConverter trong test, không kết nối DB.

## Giới hạn và ngoài phạm vi

Không chạy migration/backfill DB thật, không deploy, commit hoặc push. Không gọi AI/S3/Telegram thật trong unit/web-contract tests. Chưa đánh giá chất lượng đáp án DeepSeek trên bộ đề Vật lý chuẩn và chưa chứng nhận production. Các bug sinh thiếu câu, moderation câu hỏi cũ, payment/exporter ngoài thay đổi đã duyệt không được tự sửa.

## Danh sách file

Tổng 78 file application/test/docs trong working tree của task. Không có thay đổi dependency hoặc formatter configuration.

| File | Thay đổi |
| --- | --- |
| [backend/src/main/java/com/wedu/exam_creation/common/dto/exam/response/ExamPracticeSourceDTO.java](<../backend/src/main/java/com/wedu/exam_creation/common/dto/exam/response/ExamPracticeSourceDTO.java>) | Common DTO nguồn đề/câu có trạng thái, không kèm đáp án. |
| [backend/src/main/java/com/wedu/exam_creation/draft/usecase/DraftUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/draft/usecase/DraftUsecase.java>) | Tạo nháp tối thiểu ba câu, cố định đủ ba loại. |
| [backend/src/main/java/com/wedu/exam_creation/draft/usecase/util/DraftUtil.java](<../backend/src/main/java/com/wedu/exam_creation/draft/usecase/util/DraftUtil.java>) | Bảo đảm allocation có ít nhất một câu mỗi loại cho cấu hình mới. |
| [backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamService.java](<../backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamService.java>) | Facade nguồn câu hỏi qua common DTO cho module practice. |
| [backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamUsecase.java>) | Chặn nháp cũ chưa đủ ba loại và cung cấp nguồn đề theo owner. |
| [backend/src/main/java/com/wedu/exam_creation/practice/controller/AnswerReviewController.java](<../backend/src/main/java/com/wedu/exam_creation/practice/controller/AnswerReviewController.java>) | API chỉ moderator cho hàng chờ và sửa/duyệt đáp án. |
| [backend/src/main/java/com/wedu/exam_creation/practice/controller/PracticeController.java](<../backend/src/main/java/com/wedu/exam_creation/practice/controller/PracticeController.java>) | API teacher cho làm/nộp/lịch sử/kết quả/retry. |
| [backend/src/main/java/com/wedu/exam_creation/practice/domain/ExamAttemptEntity.java](<../backend/src/main/java/com/wedu/exam_creation/practice/domain/ExamAttemptEntity.java>) | Domain data của bài đã nộp và lịch sử chấm. |
| [backend/src/main/java/com/wedu/exam_creation/practice/domain/IPracticeRepository.java](<../backend/src/main/java/com/wedu/exam_creation/practice/domain/IPracticeRepository.java>) | Port persistence cho lượt làm, đáp án và claim worker. |
| [backend/src/main/java/com/wedu/exam_creation/practice/domain/PracticeModels.java](<../backend/src/main/java/com/wedu/exam_creation/practice/domain/PracticeModels.java>) | Value objects cho snapshot câu hỏi, câu trả lời, đáp án và kết quả chấm. |
| [backend/src/main/java/com/wedu/exam_creation/practice/domain/QuestionAnswerEntity.java](<../backend/src/main/java/com/wedu/exam_creation/practice/domain/QuestionAnswerEntity.java>) | Domain data đáp án theo phiên bản câu hỏi, nguồn/model/review. |
| [backend/src/main/java/com/wedu/exam_creation/practice/dto/PracticeDTOs.java](<../backend/src/main/java/com/wedu/exam_creation/practice/dto/PracticeDTOs.java>) | HTTP request/response cụ thể cho chuẩn bị, nộp, kết quả và review. |
| [backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/AIImageService.java](<../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/AIImageService.java>) | Đọc ảnh S3 theo key hợp lệ, giới hạn dung lượng và MIME, tạo data URL. |
| [backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImpl.java](<../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImpl.java>) | Mongo adapter, index, owner/idempotency/revision guards, lease và lịch sử kết quả. |
| [backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeSchedulingConfig.java](<../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeSchedulingConfig.java>) | Scheduler hai luồng cho worker tạo đáp án và chấm bài. |
| [backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/document/ExamAttemptDocument.java](<../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/document/ExamAttemptDocument.java>) | Document ExamAttempts, owner/exam ObjectId và snapshot. |
| [backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/document/QuestionAnswerDocument.java](<../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/document/QuestionAnswerDocument.java>) | Document QuestionAnswers tách khỏi ngân hàng câu hỏi. |
| [backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationService.java](<../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationService.java>) | Prompt text/ảnh, JSON đáp án, timeout và tích hợp usage/budget. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/AnswerReviewUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/AnswerReviewUsecase.java>) | Sửa/duyệt/cần xử lý đáp án với optimistic revision. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeJobs.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeJobs.java>) | Tạo đáp án/chấm lại bền vững, phân biệt lỗi rõ và kết quả AI unknown. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeRules.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeRules.java>) | Hash nội dung, validation và đối chiếu điểm 3/4/3, sai số/đơn vị. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeUsecase.java>) | Eligibility, submit idempotent, snapshot, lịch sử và retry theo owner/PLUS. |
| [backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java](<../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java>) | Cung cấp nội dung và trạng thái qua common DTO cho nguồn làm bài. |
| [backend/src/test/java/com/wedu/exam_creation/draft/usecase/DraftUsecaseTest.java](<../backend/src/test/java/com/wedu/exam_creation/draft/usecase/DraftUsecaseTest.java>) | Test 1-1 cho DraftUsecase; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/draft/usecase/util/DraftUtilTest.java](<../backend/src/test/java/com/wedu/exam_creation/draft/usecase/util/DraftUtilTest.java>) | Test 1-1 cho DraftUtil; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/exam/usecase/ExamServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/exam/usecase/ExamServiceTest.java>) | Test 1-1 cho ExamService; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/exam/usecase/ExamUsecaseTest.java](<../backend/src/test/java/com/wedu/exam_creation/exam/usecase/ExamUsecaseTest.java>) | Test 1-1 cho ExamUsecase; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/practice/PracticeFixtures.java](<../backend/src/test/java/com/wedu/exam_creation/practice/PracticeFixtures.java>) | Fixture deterministic dùng chung cho tests trong module practice. |
| [backend/src/test/java/com/wedu/exam_creation/practice/controller/AnswerReviewControllerTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/controller/AnswerReviewControllerTest.java>) | Test 1-1 cho AnswerReviewController; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/practice/controller/PracticeControllerTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/controller/PracticeControllerTest.java>) | Test 1-1 cho PracticeController; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/ai/infrastructure/AIImageServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/ai/infrastructure/AIImageServiceTest.java>) | Test 1-1 cho PracticeImageService; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImplTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImplTest.java>) | Test 1-1 cho PracticeRepositoryImpl; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeSchedulingConfigTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeSchedulingConfigTest.java>) | Test 1-1 cho PracticeSchedulingConfig; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationServiceTest.java>) | Test 1-1 cho AnswerGenerationService; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/AnswerReviewUsecaseTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/AnswerReviewUsecaseTest.java>) | Test 1-1 cho AnswerReviewUsecase; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeJobsTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeJobsTest.java>) | Test 1-1 cho PracticeJobs; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeRulesTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeRulesTest.java>) | Test 1-1 cho PracticeRules; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeUsecaseTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeUsecaseTest.java>) | Test 1-1 cho PracticeUsecase; kiểm behavior/contract và các lỗi liên quan. |
| [backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServiceTest.java>) | Test 1-1 cho QuestionService; kiểm behavior/contract và các lỗi liên quan. |
| [codex/api-reference.md](<../codex/api-reference.md>) | Đồng bộ context/contract/inventory và bằng chứng validation cho tính năng làm đề. |
| [codex/architecture.md](<../codex/architecture.md>) | Đồng bộ context/contract/inventory và bằng chứng validation cho tính năng làm đề. |
| [codex/business-flows.md](<../codex/business-flows.md>) | Đồng bộ context/contract/inventory và bằng chứng validation cho tính năng làm đề. |
| [codex/current-status.md](<../codex/current-status.md>) | Đồng bộ context/contract/inventory và bằng chứng validation cho tính năng làm đề. |
| [codex/database-schema.md](<../codex/database-schema.md>) | Đồng bộ context/contract/inventory và bằng chứng validation cho tính năng làm đề. |
| [codex/development-decisions.md](<../codex/development-decisions.md>) | Đồng bộ context/contract/inventory và bằng chứng validation cho tính năng làm đề. |
| [codex/module-map.md](<../codex/module-map.md>) | Đồng bộ context/contract/inventory và bằng chứng validation cho tính năng làm đề. |
| [codex/practice-implementation-report.md](<../codex/practice-implementation-report.md>) | Đồng bộ context/contract/inventory và bằng chứng validation cho tính năng làm đề. |
| [codex/source-catalog.md](<../codex/source-catalog.md>) | Đồng bộ context/contract/inventory và bằng chứng validation cho tính năng làm đề. |
| [codex/tech-stack.md](<../codex/tech-stack.md>) | Đồng bộ context/contract/inventory và bằng chứng validation cho tính năng làm đề. |
| [frontend/app/(site)/exam/[examId]/page.tsx](<../frontend/app/(site)/exam/[examId]/page.tsx>) | Nối thao tác Làm đề và eligibility vào màn xem trước. |
| [frontend/app/(site)/exam/[examId]/practice/page.tsx](<../frontend/app/(site)/exam/[examId]/practice/page.tsx>) | Màn bắt đầu/nhập/nộp bài. |
| [frontend/app/(site)/exam/attempts/[attemptId]/page.tsx](<../frontend/app/(site)/exam/attempts/[attemptId]/page.tsx>) | Màn điểm dự kiến/chính thức, câu trả lời, đáp án và lịch sử cập nhật. |
| [frontend/app/(site)/exam/attempts/page.tsx](<../frontend/app/(site)/exam/attempts/page.tsx>) | Màn lịch sử có phân trang và lọc theo đề. |
| [frontend/app/(site)/generate/[draftId]/page.tsx](<../frontend/app/(site)/generate/[draftId]/page.tsx>) | Bỏ UI chọn loại câu, dùng thông báo ba loại cố định. |
| [frontend/app/(site)/generate/new/page.tsx](<../frontend/app/(site)/generate/new/page.tsx>) | Bỏ UI chọn loại câu, dùng thông báo ba loại cố định. |
| [frontend/app/(site)/moderator/answers/page.tsx](<../frontend/app/(site)/moderator/answers/page.tsx>) | Màn moderator xem/sửa/duyệt đáp án. |
| [frontend/app/api/practice/[...path]/route.ts](<../frontend/app/api/practice/[...path]/route.ts>) | BFF allowlist method/path, cookie → Bearer, giữ lỗi và no-store. |
| [frontend/domain/entities/practice.entity.ts](<../frontend/domain/entities/practice.entity.ts>) | Types FE khớp prepare/submit/answer/attempt/result/page và nhãn trạng thái. |
| [frontend/domain/repositories/IPracticeRepository.ts](<../frontend/domain/repositories/IPracticeRepository.ts>) | Port HTTP phía server của BFF. |
| [frontend/infrastructure/repositories/PracticeRepositoryImpl.ts](<../frontend/infrastructure/repositories/PracticeRepositoryImpl.ts>) | Adapter gọi backend bằng Bearer token phía server. |
| [frontend/presentation/components/Exam/AnswerEditor.tsx](<../frontend/presentation/components/Exam/AnswerEditor.tsx>) | Form moderator chỉnh đáp án/lời giải/sai số/đơn vị. |
| [frontend/presentation/components/Exam/AnswerView.tsx](<../frontend/presentation/components/Exam/AnswerView.tsx>) | Render đáp án và lời giải. |
| [frontend/presentation/components/Exam/PracticeEntry.tsx](<../frontend/presentation/components/Exam/PracticeEntry.tsx>) | Eligibility và nút Làm đề/lịch sử ở xem trước. |
| [frontend/presentation/components/Exam/PracticeQuestion.tsx](<../frontend/presentation/components/Exam/PracticeQuestion.tsx>) | Render câu hỏi và input lựa chọn/đúng sai/trả lời ngắn dùng chung. |
| [frontend/presentation/components/Exam/PracticeShell.tsx](<../frontend/presentation/components/Exam/PracticeShell.tsx>) | Layout dùng chung cho các màn mới. |
| [frontend/presentation/components/Generate/ExamTypeNotice.tsx](<../frontend/presentation/components/Generate/ExamTypeNotice.tsx>) | Thông báo cấu hình cố định ba loại dùng chung. |
| [frontend/presentation/components/layout/Navbar.tsx](<../frontend/presentation/components/layout/Navbar.tsx>) | Liên kết lịch sử cho teacher và duyệt đáp án cho moderator. |
| [frontend/presentation/hooks/Exam/useAttemptHistory.ts](<../frontend/presentation/hooks/Exam/useAttemptHistory.ts>) | Query lịch sử theo user/đề/trang. |
| [frontend/presentation/hooks/Exam/useAttemptResult.ts](<../frontend/presentation/hooks/Exam/useAttemptResult.ts>) | Query/poll kết quả và thao tác retry. |
| [frontend/presentation/hooks/Exam/usePractice.ts](<../frontend/presentation/hooks/Exam/usePractice.ts>) | State câu trả lời trong phiên, khóa snapshot nộp trùng và cảnh báo rời trang. |
| [frontend/presentation/hooks/Generate/Child/useAlreadyStructure.ts](<../frontend/presentation/hooks/Generate/Child/useAlreadyStructure.ts>) | Bỏ chọn loại ở nháp có sẵn, chặn nháp cũ chưa đủ loại. |
| [frontend/presentation/hooks/Generate/Child/useExamStructure.ts](<../frontend/presentation/hooks/Generate/Child/useExamStructure.ts>) | Cấu hình mới cố định ba loại và tối thiểu ba câu. |
| [frontend/presentation/hooks/Moderator/useAnswerEditor.ts](<../frontend/presentation/hooks/Moderator/useAnswerEditor.ts>) | State và validation form đáp án theo loại câu. |
| [frontend/presentation/hooks/Moderator/useAnswerReview.ts](<../frontend/presentation/hooks/Moderator/useAnswerReview.ts>) | Query hàng chờ và mutation sửa/duyệt. |
| [frontend/presentation/schemas/draft.schema.ts](<../frontend/presentation/schemas/draft.schema.ts>) | Validation số câu nguyên tối thiểu ba ở BFF tạo nháp. |
| [frontend/presentation/services/PracticeService.ts](<../frontend/presentation/services/PracticeService.ts>) | Browser service cho thao tác làm bài và review. |
| [frontend/usecases/exam/PracticeRequestUsecase.ts](<../frontend/usecases/exam/PracticeRequestUsecase.ts>) | Usecase BFF cho request đã qua allowlist. |
| [backend/src/test/java/com/wedu/exam_creation/BackendApplicationTests.java](<../backend/src/test/java/com/wedu/exam_creation/BackendApplicationTests.java>) | Mock IPracticeRepository tại boundary của context test để không tạo index trên Mongo mock. |
