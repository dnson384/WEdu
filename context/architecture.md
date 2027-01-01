# Kiến trúc WEdu hiện tại

## Tối ưu sinh câu hỏi thiếu chunk/parallel/regenerate — 2027-01-01

`ai-agent-service` tổ chức lại luồng `POST /ai/generate-missing-question` theo cùng kiến trúc với sinh đáp án: route mỏng → [GenerateMissingQuestionUsecase](../ai-agent-service/app/usecases/generation/generate_missing_question.py) chia slot mỗi request thành chunk ≤5, chạy song song worker động `(3, 5, 7, 10)` → `DeepSeekProvider.generate_chunk` (1 LLM call/chunk/vòng, `max_tokens=12288`, `temperature=0.2`, timeout 120s/call cap theo wall-clock còn lại) + gate validation/check trùng `template+variables` (có lock toàn batch) → `solve_candidates` blind-solve gom cả chunk (1 LLM call) → mỗi slot lỗi/thiếu có 3 vòng regenerate riêng với feedback, reason cụ thể cuối cùng; wall guard 285s, ngưỡng dừng call 45s, call cap động `chunks * 2 * (1 + max_regen_rounds)` (override `AI_AGENT_QUESTION_MAX_TOTAL_LLM_CALLS`). Agent vẫn trả `200 questions + usage` hoặc fail-fast `502` có cấu trúc `detail.message/missing[].reason`, không partial, không đọc S3/ghi DB/usage; Java vẫn giữ `AiUsageService.begin/complete` một lần/batch và `validateGeneratedQuestions`.

Backend [AiAgentQuestionGenerationAdapter](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentQuestionGenerationAdapter.java) dùng `ai.agent.timeout-seconds: 300` (connect 5s/read 300s) và log lỗi HTTP/timeout an toàn qua [AiAgentErrorBodyFormatter](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentErrorBodyFormatter.java) (dùng chung với adapter sinh đáp án, không log secret/prompt/HTML); vẫn ném `AIGenerationException` chung để `QuestionService.generateExamQuestions` giữ transaction persist/review/Telegram như cũ. Frontend/BFF chỉ mở rộng timeout: [ExamsRepositoryImpl.generateExam](../frontend/infrastructure/repositories/ExamsRepositoryImpl.ts) Axios 350000ms và [Next route](../frontend/app/api/exam/generate/[draftId]/route.ts) `maxDuration=360`. Không đổi HTTP contract, schema MongoDB hay luồng moderator `AIQuestionGenerationService`. [Contract](../ai-agent-service/docs/contracts/generate-missing-question.md).

## Chuyển sinh đáp án sang ai-agent-service — 2026-12-29 (cập nhật 2026-12-28)

`ai-agent-service` đảm nhận sinh đáp án qua `POST /ai/generate-answers` (auth `X-Internal-Api-Key`), tách khỏi backend Java: route mỏng → `GenerateAnswersUsecase` chia chunk ≤5 câu, worker động `(3, 5, 7, 10)` theo `ceil(chunks/workers)*(120+60) <= 285` → `AnswerDeepSeekProvider.generate_chunk` (1 LLM call/chunk/vòng, 120s/call, `max_tokens=12288`, dừng nếu `batch_remaining < 45s`) + `validation` (khớp gate của `PracticeRules.validateGeneratedAnswer`/`AnswerContentService`) → mỗi câu còn lỗi/thiếu có 3 vòng regenerate riêng trong chunk (reason cụ thể cuối cùng nếu hết lượt), wall guard 285s, call cap động `ceil(N/5)*(1+max_regen_rounds)`, trả `200` kèm `answers` (tập con), `missing[{id, reason}]` và `usage` tổng hợp. Agent không đọc S3, không ghi DB/usage Java; Java đọc S3 (`AIImageService.dataUrl`) rồi gửi `imageDataUrls` (Option A), không cấp AWS credential cho Python. Usage/budget vẫn do `AiUsageService.begin/complete` ở Java quản lý một lần cho cả batch với `usage` tổng hợp từ agent.

[PracticeSubmissionService](../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionService.java) giữ ranh giới `NOT_SUPPORTED`, gom tất cả câu cần sinh (đã claim) thành một batch, submit một Future qua [AiAgentAnswerGenerationAdapter](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentAnswerGenerationAdapter.java) trên `aiAnswerExecutor` với `ANSWER_NANOS=300s` (`REQUEST_NANOS=340s`), read timeout 300s; `usage.complete` một lần, validate từng item rồi `finishAnswer(..., "READY", null)` riêng cho câu hợp lệ, câu thiếu gán `UNKNOWN`/`FAILED` với message chung và trả `503 ANSWER_GENERATION_INCOMPLETE` để retry chỉ câu chưa `READY`. Lỗi transport/crash bất ngờ vẫn `failAll` toàn batch; lease `claimAnswer` 360s. `AIShortAnswerGradingService` vẫn dùng `AIAnswerGenerationService.request()` chung cho HTTP/ảnh/usage. [Contract](../ai-agent-service/docs/contracts/generate-answers.md), [luồng](business-flows.md#chuyển-sinh-đáp-án-sang-ai-agent-service--2026-12-29).

## Agent verify câu hỏi thiếu (CCAR-F) — 2026-12-25

`ai-agent-service` là FastAPI độc lập cho luồng sinh câu thiếu. `POST /ai/generate-missing-question` (auth `X-Internal-Api-Key`, hằng thời gian) nhận batch `GenerateQuestionRequestDTO[]` có `existingQuestions` → route mỏng → `GenerateMissingQuestionUsecase` (orchestrator) → provider LLM (DeepSeek-compatible). Agent loop: build context theo spec, generate candidate, gate xác định (metadata/options/placeholder-variables), check trùng canonical `template+variables` (existing + accepted-new), blind-solve nội bộ để loại câu không giải được/không đủ dữ kiện, regenerate chỉ câu lỗi/thiếu đến `max_regen_rounds`; fail-fast 502 khi không đủ. Trả `AIListQuestionsResponseDTO` gồm `questions` và `usage` tổng hợp optional. Agent không ghi DB, không lưu đáp án blind-solve, không log secret.

Backend nối qua `AiAgentQuestionGenerationAdapter` (config `ai.agent.*`, timeout hữu hạn, header nội bộ). `QuestionService.generateExamQuestions` (PLUS, ngoài transaction) vẫn tính thiếu/gom `existingQuestions`; trước khi gọi agent gọi `AiUsageService.begin(model)` để giữ budget gate, sau đó `complete(...)` với usage tổng hợp từ agent (option a). Kết quả vẫn qua `validateGeneratedQuestions` rồi lưu `PENDING_REVIEW` + `QuestionsReview` trong transaction ngắn, Telegram best-effort. `AIQuestionGenerationService` (DeepSeek trực tiếp) vẫn còn cho luồng moderator regenerate hiện có.

## Ranh giới ai-agent-service — 2026-12-24

> Snapshot lịch sử thời scaffold; luồng hiện tại đã được triển khai và cập nhật ở mục 2027-01-01 phía trên.

[ai-agent-service](../ai-agent-service) là service FastAPI độc lập, tách khỏi backend Java; hiện mới là scaffold hợp đồng cho `POST /ai/generate-missing-question` với auth nội bộ `X-Internal-Api-Key` (so sánh hằng thời gian với `AI_AGENT_INTERNAL_API_KEY`, fail-fast khi thiếu cấu hình), `GET /health` không auth. Luồng dự kiến: backend gửi batch `GenerateQuestionRequestDTO` (đã kèm `existingQuestions`) → route mỏng → `GenerateMissingQuestionUsecase` → trả `AIListQuestionsResponseDTO`. Usecase hiện là stub trả `questions: []`, không gọi LLM, không dùng DB/usage/Telegram; backend vẫn chạy `AIQuestionGenerationService` như cũ và chưa có adapter gọi sang service này. Không chia sẻ secret qua `NEXT_PUBLIC_*` hoặc log. [Contract](../ai-agent-service/docs/contracts/generate-missing-question.md), [API](api-reference.md#endpoint-ai-agent-sinh-câu-thiếu--2026-12-24).

## Chấm điểm theo tỷ lệ định dạng 45/40/15 — 2026-12-21

PracticeRules dùng cấu hình tỷ lệ định dạng chung trong [MatrixAllocation.pointsForType](../backend/src/main/java/com/wedu/exam_creation/common/util/MatrixAllocation.java). Backend vẫn là nơi tính điểm, frontend đọc Score.earned/maximum và total từ result. Transaction, claim, cache đánh giá AI và persistence vẫn theo luồng practice hiện tại.

## Phân bổ lệnh hỏi khi tạo đề — 2026-12-21

Backend dùng [MatrixAllocation](../backend/src/main/java/com/wedu/exam_creation/common/util/MatrixAllocation.java) chung cho thuật toán draft và đối soát exam, giữ ranh giới DTO/service, selectedCount và limit theo số câu thực tế. [QuestionService](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java) kiểm tra AI theo thứ tự request trước khi ExamPersistenceService ghi transaction câu chờ duyệt/review/Exam. Frontend hai hàm transform matrix dùng [questionCommandCount](../frontend/presentation/utils/questionCommandCount.ts). Exporter [MatrixExportData](../exporter-service/src/routes/exporter/usecase/util/MatrixExportData.ts) quy đổi tại bước chuẩn bị dữ liệu cả hai bảng. Không thêm dependency, route hoặc persistence.

## Worker hết hạn PLUS — 2026-12-20

UserJobs thuộc user/usecase, sử dụng Clock UTC từ AppConfig và IUserRepository.expirePlusAccounts; UserRepositoryImpl thực hiện partial conditional updateMulti. Spring scheduling được bật độc lập cờ payment, dùng scheduler hiện có. UserIndexConfig tạo index compound trên Users khi ApplicationReadyEvent. Giữ mapper kiểm tra quyền hiệu lực và transaction cấp PLUS từ payment hiện hành. [Job](../backend/src/main/java/com/wedu/exam_creation/user/usecase/UserJobs.java).

## Lưu trữ practice và chấm lại theo thay đổi đáp án — 2026-12-20

PracticeRepositoryImpl ghi tổng điểm, snapshot điểm từng câu và đáp án trong ExamAttempts.result bằng một cập nhật document. Detail/list đọc trực tiếp snapshot/result theo owner, bỏ truy vấn ExamResults. QuestionAnswers dùng ID Questions, AnswerReviewUsecase đọc câu hỏi qua QuestionService.findPracticeByIds. CAS updatedAt cập nhật đồng thời nội dung/trạng thái và cờ needsRegrade trên đáp án. Worker scheduleRegrade lấy cờ đã commit và đánh dấu các bài liên quan trong một transaction, tránh bỏ sót bài được nộp đồng thời với duyệt. FinishAttempt giữ transaction kiểm tra claim, cờ cập nhật và reference hiện hành trước khi ghi; thất bại giữ điểm cũ. [Module](../backend/src/main/java/com/wedu/exam_creation/practice), [schema](database-schema.md#dữ-liệu-làm-đề--2026-12-20).

## Model ma trận dùng chung — 2026-12-02

Draft và exam dùng chung MatrixItemEntity/MatrixDetailItemEntity trong common/domain/entity và MatrixItemDocument/MatrixDetailItemDocument trong common/infrastructure/document. LessonDraft/LessonExam vẫn thuộc feature riêng; entity và document vẫn tách biệt, mapper hiện có thực hiện copy dữ liệu. Không thêm service, dependency hoặc đổi ranh giới HTTP. [Shared entities](../backend/src/main/java/com/wedu/exam_creation/common/domain/entity/MatrixItemEntity.java), [shared documents](../backend/src/main/java/com/wedu/exam_creation/common/infrastructure/document/MatrixItemDocument.java).

## Ranh giới AI chấm và practice — 2026-12-01

AIShortAnswerGradingService thuộc ai, chỉ nhận DTO common và không import practice. Prompt, strict JSON, model, provider transport/ảnh/usage/budget nằm trong ai; AIAnswerGenerationService.request dùng chung để không nhân đôi HTTP/ảnh/usage. PracticeGradingService giữ snapshot/reference selection/cache/claim persistence/điểm và được submit lẫn worker dùng chung. Gọi AI ngoài Mongo transaction, executor aiAnswerExecutor hiện có; AI không trả điểm trực tiếp mà accepted/reason/model, backend tính đủ điểm/0. Retry dùng lại completed evaluation; timeout/error giữ bài, regrade lỗi giữ điểm cũ. [Files/validation](short-answer-ai-grading-report.md).

## Ranh giới AI sinh đáp án và practice — 2026-11-30

PracticeSubmissionService chuyển snapshot Question thành GenerateAnswerRequestDTO, submit Future<AIAnswerResponseDTO> tới AIAnswerGenerationService.generate. AIAnswerGenerationService (ai/usecase) giữ prompt/provider HTTP/parse/usage và AIImageService (ai/infrastructure) chuẩn bị ảnh S3; không phụ thuộc domain/usecase practice. Bean aiAnswerExecutor do AIAnswerGenerationConfig cung cấp; PracticeSchedulingConfig chỉ còn scheduler cleanup/regrade.

Sau Future, practice map DTO thành Answer và gọi PracticeRules.validateGeneratedAnswer: yêu cầu content, kiểm đáp án theo loại/template/variables và ảnh thuộc snapshot. Chỉ sau validation mới finishAnswer/grade/finishAttempt. Không thay transaction boundary NOT_SUPPORTED, các guard/token/revision hoặc dữ liệu lưu. Prompt/request provider có cùng fields trước đây. [Report/tests](ai-answer-module-refactor-report.md).

**Cập nhật 2026-12-28:** sinh đáp án submit/retry chuyển sang [ai-agent-service](#chuyển-sinh-đáp-án-sang-ai-agent-service--2026-12-28); PracticeSubmissionService gửi một batch `AiAgentAnswerRequestDTO` kèm `imageDataUrls`, không còn gọi `AIAnswerGenerationService.generate`. `AIAnswerGenerationService.request` vẫn dùng chung cho `AIShortAnswerGradingService`; `generate()` đã bị xóa 2026-12-31.

## Nội dung đáp án dùng chung cấu trúc câu hỏi — 2026-11-29

PracticeModels.Answer thêm ContentDTO content, giữ explanation legacy. AnswerContentService chuẩn hóa legacy khi hiển thị, kiểm template/variables, chuẩn bị ảnh sửa và ký URL trên bản DTO; không sửa dữ liệu gốc. PracticeRules kiểm nội dung mới và giữ quy tắc chấm cũ; AIAnswerGenerationService bắt buộc AI trả content; PracticeRules.validateGeneratedAnswer kiểm ảnh thuộc snapshot đầu vào. PracticeUsecase hiển thị content ở result/history; AnswerReviewUsecase trả bản đã ký URL, chuẩn bị upload trước CAS revision và chỉ dọn ảnh mới khi chắc chắn chưa ghi/đã conflict. Lỗi ghi Mongo không xác định kết quả không xóa ảnh để tránh làm hỏng dữ liệu có thể đã lưu.

FE AnswerView dùng ReferencedContent; AnswerEditor dùng QuestionContentEditor. useQuestionContentEditor tách state/tham chiếu/preview URL thành hook chung cho useAnswerEditor và usePendingQuestionEdit. BFF forward FormData PATCH moderator, adapter Axios tự tạo boundary. [Files và giới hạn](answer-content-implementation-report.md).

## Xử lý submit đồng bộ — 2026-11-29

PracticeUsecase.submit/retry lưu hoặc lấy snapshot rồi gọi bean PracticeSubmissionService.complete; cả hai ranh giới dùng NOT_SUPPORTED để suspend transaction caller. Service claim bài theo owner và claim từng đáp án theo question/version bằng Mongo findAndModify; request đồng thời chờ/tái sử dụng kết quả thay vì gọi AI trùng. AIAnswerGenerationService chạy trên executor giới hạn 4 luồng, queue16; request chờ Future có timeout, chỉ caller lưu đáp án qua claim token. BFF và FE giữ request đến khi nhận AttemptDetail đầy đủ. PracticeJobs chỉ dọn lease hết hạn và chấm lại từ đáp án hiện có, không tạo placeholder hoặc gọi AI. Lease hết hạn thành UNKNOWN/WAITING_ANSWERS, chỉ submit/retry chủ động mới gọi AI tiếp. [Bằng chứng, giới hạn và validation](practice-synchronous-submit-report.md).

## Transaction sinh đề sau khi tách AI — 2026-11-29

ExamUsecase.generateExam và hai overload QuestionService.generateExamQuestions dùng NOT_SUPPORTED: suspend transaction caller nếu có trong lúc đọc/chuẩn bị/gọi AI. ExamGeneratedDTO là DTO nội bộ có pendingQuestions; câu AI nhận ObjectId hợp lệ trước ghi để groups tham chiếu ổn định. ExamPersistenceService.save là bean riêng có @Transactional; gọi QuestionService.savePendingQuestions (MANDATORY) để insert PENDING_REVIEW + tạo review, rồi lưu Exam cùng transaction. Trả khỏi proxy writer nghĩa là commit đã hoàn tất; coordinator mới gọi notifyGeneratedQuestions ngoài transaction, bắt lỗi Telegram và chỉ log loại lỗi. Không thay MongoTransactionManager/HTTP contract/schema. [Regression tests và giới hạn](exam-generation-transaction-report.md).

## Ranh giới làm bài và đáp án — 2026-11-29

Frontend Practice hooks → PracticeService → Next `/api/practice/[...path]` (allowlist method/path) → PracticeRequestUsecase/IPracticeRepository/PracticeRepositoryImpl → backend practice controllers/usecases → IPracticeRepository → Mongo adapter. Module mới giữ entity/document tách riêng, dùng PracticeModels cho các value object snapshot. Teacher API có method security, owner filter và PLUS check; moderator API chỉ ROLE_MODERATOR. AI chạy theo submit/retry đồng bộ qua PracticeSubmissionService, không giữ transaction DB trong lúc HTTP; lease hết hạn thành UNKNOWN, không tự gọi lại AI chưa rõ kết quả. Bài nộp lưu trước xử lý, restart không phụ thuộc browser còn mở. Snapshot lưu S3 key, DTO ký URL khi đọc. [Chi tiết](practice-implementation-report.md).

## Ranh giới payment/AI sau gỡ refund — 2026-11-19

Flow refund đã gỡ; QuestionService đọc lại active/effective PLUS qua UserService trước actual AI call, bỏ transaction/hold/receipt riêng của refund. Exam transaction và AI usage/budget hiện có giữ nguyên. PaymentUsecase grant PLUS không còn mở RefundAccount; mail outbox chỉ gửi payment events và loại refundId lịch sử khỏi claim. Migration storage không phụ thuộc refund persistence. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md).

## Frontend origin cho Google/OTP qua proxy — 2026-11-18

Next BFF dùng `getFrontendOrigin` trong [flow.ts](../frontend/app/api/auth/flow.ts): ưu tiên origin của biến server-only `FRONTEND_URL`, fallback `request.nextUrl.origin` khi không cấu hình. Chỉ chấp nhận URL HTTP(S) không chứa credentials; không suy ra redirect origin từ forwarded headers. Google callback dùng origin này cho thành công, OTP và lỗi; Google start dùng cho redirect lỗi thiếu backend. `requireSameOrigin` dùng cùng origin và vẫn từ chối `sec-fetch-site=cross-site`. Backend OAuth/session/handoff và JWT cookies giữ contract hiện tại. Cấu hình frontend và backend `FRONTEND_URL` cần cùng public origin. [Validation](current-status.md#frontend-origin-cho-googleotp-qua-proxy--2026-11-18).

## Payment embedded VNPay - 2026-11-18

PaymentOrderEntity references VnpayTransactionEntity; PaymentOrderDocument embeds VnpayTransactionDocument. PaymentMapper maps the nested object directly. PaymentRepositoryImpl reads/writes one order document, without provider lookups or joins. Its conditional revision update writes provider result fields via dotted paths and preserves a concurrently updated verification timestamp. A single atomic claim checks order ID, owner and the nested 30-second throttle. PLUS/outbox changes still share the existing Mongo transaction.

PaymentStorageMigrationRunner -> PaymentStorageMigrationUsecase -> IPaymentStorageMigrationRepository/PaymentStorageMigrationRepositoryImpl handles opt-in preflight and per-order transactions. Normal startup checks ObjectId ownership, embedded provider presence and absence of legacy root fields. Migration must run in maintenance with other writers stopped and this instance's scheduling/refund mutations disabled. [Operation and sources](payment-storage-refactor-report.md).

## Migration Java có cờ bật — 2026-11-14

AuthMigrationRunner chỉ đăng ký khi auth.migration.enabled=true; mặc định tắt. Runner có thứ tự trước AuthIndexConfig. Nghiệp vụ preflight/chuẩn bị changes ở AuthMigrationUsecase; đọc legacy Users, drop index dẫn xuất và partial bulk writes ở AuthMigrationRepositoryImpl qua domain port. Opaque ID giữ nguyên ObjectId/string, không serialize lại ID; không log email/password/token, chỉ log số user đã xử lý. AuthIndexConfig tạo/reuse unique email/Google và TTL indexes sau migration. DDL và bulk update không là một transaction; cần maintenance window và có thể chạy lại nếu bị gián đoạn. [Validation](auth-java-migration-implementation-report.md).

## Callback Google dưới /auth — 2026-11-14

Google redirect về `/auth/login/oauth2/code/google`; Spring OAuth2LoginAuthenticationFilter nhận qua redirection baseUri `/auth/login/oauth2/code/*`, trong filter chain chỉ match callback Google chính xác và endpoint bắt đầu OAuth. JWT filter bỏ qua đúng callback mới theo SecurityConstants; callback cũ/đường dẫn liền kề không public. Backend tiếp tục chuyển handoff sang Next `/api/auth/google/callback`. [Validation](google-auth-implementation-report.md#callback-google-dưới-auth--2026-11-14).

## Email trực tiếp và MIXED — 2026-11-13

Lookup user dùng email canonical với unique index trực tiếp; EmailNormalizer là common utility, không tạo field dẫn xuất. Google exchange không tìm user bằng sub; hasGoogleLink kiểm sub sau lookup email. Link usecase quyết định LOCAL/MIXED có password → MIXED, GOOGLE → GOOGLE; repository conditional partial update ghi loginMethod và googleSubject trong transaction hiện có. Google đổi email không tự tìm lại user theo sub; unique sub chặn gắn cùng identity vào user khác. [Validation mới](email-login-method-implementation-report.md).

## Authentication OTP/Google — 2026-11-13

VerificationController → VerificationUsecase → IVerificationRepository/VerificationRepositoryImpl; tách entity/document/MapStruct và HTTP DTO. Liên feature qua UserService; token dùng AuthUsecase.generateToken và RefreshTokenService hiện có. TransactionTemplate bao consume OTP/create hoặc link user/refresh metadata; SMTP nằm ngoài transaction. Rate limit là rolling60 phút với revision CAS; expiry kiểm tra ở usecase/query, TTL chỉ cleanup.

OAuth dùng filter chain riêng chỉ cho hai endpoint Google, session tạm tối đa10 phút và NullSecurityContextRepository. Chain nghiệp vụ tiếp tục STATELESS/JWT. OidcUserService chỉ xác minh identity; success handler không tạo user/cấp JWT, xóa session rồi chuyển mã handoff ngẫu nhiên/hash lưu DB, hạn60 giây/dùng một lần/ràng buộc trình duyệt. Next callback đổi mã qua backend bằng verifier HttpOnly; JWT không xuất hiện trong URL/JSON browser. Next đặt cookie accessToken300s/refreshToken7d, HttpOnly/SameSite=Lax/Secure production.

Frontend page → hook → AuthService → Next BFF → usecase → port/adapter → Spring. RegisterUsecase giữ luồng cũ với response chờ OTP mới; VerificationUsecase phía Next phục vụ metadata/verify/resend/exchange. Shared GoogleAuthButton và OTP page tránh lặp UI. Mutation BFF kiểm Origin, auth responses no-store. [Chi tiết/evidence](google-auth-implementation-report.md). Các mô tả OAuth partial trước đây được thay thế trong phạm vi này.

## Ranh giới xuất ma trận đề — 2026-11-12

Giữ UI → hook/service → Next BFF → usecase/repository adapter → Java → Express → binary quay về browser. Java [ExporterController](../backend/src/main/java/com/wedu/exam_creation/exporter/controller/ExporterController.java) kiểm ROLE_TEACHER; [ExamUsecase.getExamMatrixById](../backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamUsecase.java) đọc snapshot qua repository với examId/userId và map common DTO. Không expose domain entity xuyên feature, không đọc Questions/Drafts hoặc gọi S3 cho ma trận. BFF giữ status lỗi arraybuffer; frontend tách tải Blob khỏi component.

Express [GenerateMatrixWordFileUsecase](../exporter-service/src/routes/exporter/usecase/generateMatrixWordFile.ts) dựng DOCX qua builder bảng, không đi qua converter ảnh/math của đề. Không thêm persistence, job, dependency hoặc thay cấu hình service. [Contract](api-reference.md#xuất-ma-trận-đề--2026-11-12), [validation](matrix-export-implementation-report.md).

Style theo mẫu có bước chuẩn bị [MatrixExportData](../exporter-service/src/routes/exporter/usecase/util/MatrixExportData.ts) tách tổng hợp số câu, chuẩn hóa nhãn/gộp mức độ và tính điểm khỏi phần tạo XML bảng. Builder dùng cùng helper cho cell/header/body/summary của hai bảng; page/font cấu hình ở usecase. Tất cả là presentation lúc xuất, không thay domain snapshot hoặc contract liên service.

## Refund boundaries — 2026-11-09

**Đã gỡ khỏi phạm vi KLTN ngày 2026-11-19.** Không còn route, service, job hoặc model runtime của flow này. Dữ liệu lịch sử không bị xóa trên DB thật. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md) ghi nhận phạm vi hiện hành; [báo cáo cũ](refund-implementation-report.md) chỉ là lịch sử triển khai.

## Snapshot hiện tại — 2026-11-06

Đối chiếu source/config tại commit `abcde6e`. Các ranh giới dưới đây gồm module payment, quản lý AI và kiểm duyệt câu hỏi đã có source. Payment dùng chung transaction xử lý kết quả IPN/querydr/Return, không coi browser redirect tự nó là xác nhận; ranh giới BFF/JWT và backend owner/role giữ nguyên.

Các mục có ngày cũ là bằng chứng lịch sử của từng lần triển khai; khi mâu thuẫn, dùng snapshot hiện tại và source được dẫn. Không suy ra production hoặc kiểm thử end-to-end đã đạt từ việc có code.

## Khu vực ADMIN hai tính năng — 2026-11-01

Frontend thêm khu vực tài khoản ADMIN theo đúng component → hook → service → BFF → usecase → port/adapter → backend hiện có. Phân quyền backend, persistence và wire contract giữ nguyên. AdminUserEntity dùng isActive nullable của CommonUserResponseDTO; không sửa profile UserEntity/isActived toàn hệ thống.

Logic query, search, client pagination, bảo vệ target, mutation confirmation và chống double-submit nằm tại useAdminUsers; row/dialog/page tập trung render và tương tác. Native dialog quản lý open/focus/cancel tại component. Query cache tách theo current admin ID và keyword, mutation không tự retry, luôn invalidate các query người dùng của admin hiện tại. BFF GET thêm private,no-store. Role landing được tập trung trong getRoleHome, tránh lặp điều kiện login/home.

[Hook](../frontend/presentation/hooks/Admin/useAdminUsers.ts), [role mapping](../frontend/presentation/utils/roleNavigation.ts), [adapter](../frontend/infrastructure/repositories/AdminRepositoryImpl.ts).


## Quản lý usage/budget AI — 2026-11-01

`/admin/ai` → useAiManagement → AiManagementService → Next BFF → frontend AiManagementUsecase → IAiManagementRepository/AiManagementRepositoryImpl → AiManagementController → backend AiManagementUsecase → IAiUsageRepository/AiUsageRepositoryImpl → MongoDB. Controller ROLE_ADMIN/no-store, UI chỉ render; hook giữ query/filter/form/mutation và chống submit lặp. SVG chart/metric/status/budget components dùng lại; không thêm thư viện biểu đồ.

AIQuestionGenerationService → AiUsageService.begin → trạng thái tháng/budget/số dư → ghi STARTED → HTTP DeepSeek → AiUsageService.complete → parse câu hỏi như cũ. Tất cả method repository usage/config có `@Transactional(propagation=NOT_SUPPORTED)`: tạm suspend transaction caller, ghi/đọc độc lập, rồi resume. Không thay đổi ranh giới transaction của luồng sinh đề; không có distributed transaction hoặc reservation. Ghi hoàn tất thất bại giữ bản STARTED unknown, log thông báo chung và không retry request có tính phí.

DeepSeekBalanceService là adapter HTTP có cache process-local 60 giây và timeout connect/read riêng 5 giây; trả DTO snapshot cho usecase, không expose key. AiPricingProperties cung cấp giá USD/triệu token; usage giữ giá/version tại thời điểm bắt đầu. Entity/document/HTTP DTO tách riêng; MapStruct map document, usecase map HTTP DTO, repository chỉ trả entity/scalar. [Repository](../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/repository/AiUsageRepositoryImpl.java), [usage service](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiUsageService.java), [schema](database-schema.md#quản-lý-usagebudget-ai--2026-11-01).

## Kiểm duyệt câu hỏi AI — 2026-10-31

ReviewPage/PendingQuestionCard → usePendingQuestions → ModeratorService → Next POST [id]/[action] → frontend ReviewPendingQuestionUsecase → moderator port/adapter → ModeratorController → backend ReviewPendingQuestionUsecase. Backend điều phối QuestionService, QuestionReviewService, ChapterService và AIQuestionGenerationService; controller không chứa nghiệp vụ.

Gọi AI đồng bộ ngoài transaction, không tự retry. Sau khi validate output, TransactionTemplate kiểm lại Questions.status/updatedAt và reviewRevision, touch phiên bản câu gốc, rồi lưu snapshot/counter/revision. Approve/final reject đổi status và xóa review trong cùng transaction. Conditional writes cùng việc chạm Questions ở mọi mutation chống ghi đè/trùng kết quả; xung đột Mongo transient transaction được đổi thành 409 ở review usecase. Không ngăn nhiều lần gọi AI song song hoặc giải quyết outcome commit mất phản hồi.

QuestionService đọc review theo batch cho tối đa 10 câu, attach common DTO. questionReview giữ snapshot models riêng, mapper chỉ nhận/trả common DTO giữa service/usecase, repository chỉ nhận entity/scalar. Editor dùng overload updatePendingContent có transaction để cập nhật đúng snapshot cuối hoặc nội dung gốc. Editor cleanup ảnh mới khi IOException hoặc ConflictException; RuntimeException khác truyền ra ngoài và không cleanup, ảnh cũ luôn giữ. Quy tắc này cập nhật mô tả cleanup ở snapshot editor cũ bên dưới. AI service ghi loại exception và trả thông báo chung thay vì log/trả provider error chứa dữ liệu nhạy cảm; helper getStringBuilder dựng phần đặc tả prompt.

[Coordinator](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecase.java), [QuestionService](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java), [review usecase](../backend/src/main/java/com/wedu/exam_creation/questionReview/usecase/QuestionReviewUsecase.java).


## Editor câu hỏi và lưu ảnh — 2026-10-29

PendingQuestionCard chỉ giữ trạng thái mở form; PendingQuestionEditForm/QuestionContentEditor render editor dùng lại cho câu và phương án. usePendingQuestionEdit giữ draft/LaTeX/image descriptions/File/blob URL, validation, multipart và mutation; questionContentEditor utils phân tích/serialize references. ReferencedContent dùng lại cho QuestionContent/MultipleChoiceContent và preview, render mô tả như text thay vì src ảnh. Hủy không upload, unmount revoke object URLs. Lưu thành công gọi cache invalidation danh sách, câu vẫn PENDING_REVIEW.

Form → ModeratorService → Next PATCH → EditPendingQuestionUsecase frontend → IModeratorRepository/adapter → ModeratorController → EditPendingQuestionUsecase backend → QuestionService → IQuestionRepository/QuestionRepositoryImpl. Moderator edit usecase validate phiên bản/nội dung, điều phối upload/cleanup; QuestionService nhận/trả common DTO và map ContentEntity, repository nhận entity và dùng MongoTemplate conditional update (_id/status/updatedAt). Chỉ set question/options/updatedAt; không thay quyền, status, metadata, questionReview hoặc exam generation.

QuestionImageReference nhận diện media/ keys theo convention storage hiện có. GET pending không ký URL cho mô tả AI. S3 upload không nằm trong Mongo transaction; cleanup chỉ cho media mới khi chưa thử update hoặc conflict xác định không ghi. Outcome DB không rõ thì giữ ảnh mới; ảnh cũ luôn giữ để tránh ảnh hưởng đề đã có. updatedAt chống stale editor/concurrent update, không thêm field/index persisted. [Contract](api-reference.md), [flow](business-flows.md).

## Đọc hàng chờ câu hỏi — 2026-10-27

Ranh giới phân trang: `IQuestionRepository.findPending`/adapter chỉ trả `List<QuestionEntity>`; `countPending` trả long. Cả hai dùng chung private `pendingQuery` để giữ bộ lọc nhất quán. `QuestionService.findPending` ở tầng usecase điều phối count/list, chuyển entity qua mapper và tạo `PendingQuestionPageDTO` với metadata phân trang. Không wrapper entity/DTO phân trang trong infrastructure; đã xóa QuestionPageEntity. HTTP contract giữ nguyên.

Frontend review đã nối theo component → hook → presentation service → Next BFF → usecase → port/adapter → backend moderator. ModeratorController giữ mỏng, ModeratorUsecase validate page/filter và điều phối ChapterService.getAll, QuestionService.findPending, S3Service.generatePresignedUrl. Query/count/skip/limit nằm trong question repository; dữ liệu liên feature là common DTO, không expose entity. QuestionDTOMapper tạo DTO độc lập để việc ký ảnh không ghi vào persistence. Search chương/bài xác định IDs từ danh mục, OR với template rồi phân trang Questions; không join/import model từ questionReview. Không đổi schema hoặc ranh giới importer/exam generation. [Contract](api-reference.md), [wiring](module-map.md).

## Collection câu hỏi cần duyệt — 2026-10-26

questionReview có entity/document snapshot và Content/Variables nội bộ; không import model hoặc mapper từ question. QuestionReviewMapper componentModel=spring tự ánh xạ nested models. Luồng vẫn QuestionService.generateExamQuestions (@Transactional) → lưu Questions → QuestionReviewService → QuestionReviewUsecase → IQuestionReviewRepository → QuestionReviewRepositoryImpl → QuestionsReview. Liên module chỉ truyền List<String> IDs tới service; transaction/schema fields/API giữ nguyên. Collection name QuestionsReview theo chỉnh sửa source hiện tại; không đổi lại QuestionsToReview.

Bằng chứng: [QuestionReviewDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/QuestionReviewDocument.java), [RegeneratedQuestionEntity](../backend/src/main/java/com/wedu/exam_creation/questionReview/domain/entity/RegeneratedQuestionEntity.java), [RegeneratedQuestionDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/RegeneratedQuestionDocument.java), [QuestionReviewMapper](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/mapper/QuestionReviewMapper.java).

## Trạng thái câu hỏi — 2026-10-26

QuestionService quyết định trạng thái ban đầu trước persistence: public insertFromDocx cho parse gán APPROVED; nhánh AI gọi method private với PENDING_REVIEW. QuestionEntity ↔ QuestionMapper ↔ QuestionDocument giữ String status. Không đổi ranh giới service, HTTP DTO hoặc quyền; không lọc status khi sinh đề.

Bằng chứng: [QuestionService](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java), [QuestionDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/QuestionDocument.java).

## Kiểm duyệt S3 — cập nhật 2026-10-25

Frontend giữ ranh giới component → hook → service → Next BFF → usecase → repository/adapter. Backend ModeratorController mỏng; [ModeratorUsecase](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java) điều phối storage/import/mail. StoredDocumentFile bọc bytes S3 thành MultipartFile, validateDocumentFile dùng chung với upload. Bản chỉnh sửa chỉ tồn tại trong request, không persist S3; subject lấy từ key gốc. Importer/Pandoc không thay đổi.

Approve import xong mới xóa gốc; trả fileDeleted=false khi chỉ bước xóa lỗi. Reject validate email/lý do, xác nhận tồn tại, xóa rồi gửi email text/plain một lần; mail lỗi chỉ log loại exception, không Telegram/retry. Không transaction phân tán hoặc trạng thái moderation bền vững; UI chỉ giữ cleanupKeys trong phiên hiện tại, không chống race/restart/mất phản hồi. Preview sandbox dùng chung cho bản gốc và File cục bộ.

[API](api-reference.md#duyệttừ-chối-tệp--2026-10-25), [validation](current-status.md#kiểm-duyệt-tệp-s3--2026-10-25). Các nhận định list/parse độc lập trong snapshot cũ bên dưới được thay thế bởi phần này; thiếu persisted audit vẫn giữ.


Khảo sát source, manifest và configuration trong working tree ngày 2026-10-24, gồm cả thay đổi chưa commit. Phiên bản dưới đây là khai báo dependency, không xác nhận môi trường triển khai. Không đọc nội dung `.env`; không chạy build/test hoặc gọi dịch vụ ngoài trong lần cập nhật tài liệu này.

## Đọc cùng bộ context

Refactor frontend 2026-10-25: [QuestionFilesPage](../frontend/app/(site)/moderator/question-files/page.tsx) chỉ render dữ liệu/props từ [useQuestionFiles](../frontend/presentation/hooks/Moderator/useQuestionFiles.ts). Hook giữ auth, query/mutation, state/ref chống gửi lặp, xử lý lỗi/thông báo, cache/refetch và định dạng dung lượng/thời gian; giao tiếp ModeratorService theo luồng phân lớp hiện có. Native dialog giữ logic focus/Escape riêng của component. Không đổi API, query key, quyền hoặc luồng xóa.

Cập nhật 2026-10-25: xóa question file dùng DELETE qua BFF/port/adapter hiện có; backend moderator usecase giới hạn key trước khi gọi `S3Service.deleteFile`, giữ storage là ranh giới AWS. Chỉ xóa object hiện tại bằng DeleteObject; không purge version history hoặc xóa câu hỏi đã import. UI chỉ cập nhật cache sau khi DELETE thành công, sau đó refetch danh sách. [API](api-reference.md), [usecase](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java), [UI](../frontend/app/(site)/moderator/question-files/page.tsx).

[Tech stack](tech-stack.md): dependencies/lệnh/config. [Module map](module-map.md): controllers, usecases, ports/adapters, DTO/models và HTTP endpoints. [Business flows](business-flows.md): nghiệp vụ/auth/review/giao dịch. [Database schema](database-schema.md): document fields/references/states. [Current status](current-status.md): định nghĩa implemented/partial/missing/unknown và phân loại feature. Các mô tả bên dưới có nguồn đối chiếu tại mục Bằng chứng cuối file.

## 1. Module và tech stack

| Module | Công nghệ từ manifest/configuration |
| --- | --- |
| `frontend/` | Next.js `^16.1.6`, React/React DOM `19.2.3`, TypeScript `^5`, TanStack React Query `^5.90.21`, Axios `^1.13.2`, Tailwind CSS `^4` qua PostCSS, JOSE `^6.2.3`, KaTeX `^0.16.32`. Framer Motion, Lucide và DOMPurify cũng nằm trong dependencies. |
| `backend/` | Java 17, Spring Boot `4.0.6`, Spring MVC, Security/OAuth2 Client, Data MongoDB, Mail, JJWT `0.13.0`, AWS SDK S3 `2.46.16`, Tika `3.3.1`, MapStruct `1.6.3`, Lombok, Springdoc OpenAPI `3.0.3`. Maven wrapper trỏ Maven `3.9.14`. |
| `exporter-service/` | Express `^5.2.1`, TypeScript `^6.0.3`, tsx `^4.23.0`, docx `^9.7.1`, JSZip `^3.10.1`, MathJax Full `^3.2.1`, mathml2omml `^0.5.0`, image-size `^2.0.2`. ESM, `NodeNext`, strict TypeScript. |

Zod được import trong frontend schema/API; lockfile chứa `4.3.2` qua dependency gián tiếp, nhưng manifest chưa khai báo trực tiếp. Hai manifest npm không cố định Node runtime; `@types/node` không xác định runtime.

Nguồn: `frontend/package.json`, `frontend/package-lock.json`, các config TypeScript/ESLint/PostCSS; `backend/pom.xml`, `.mvn/wrapper/maven-wrapper.properties`; `exporter-service/package.json`, `tsconfig.json`.

## 2. Luồng tổng thể

```mermaid
flowchart LR
  UI[Next.js UI / hooks] --> PS[presentation/services]
  PS --> API[Next.js app/api]
  API --> UC[Frontend usecases]
  UC --> REPO[Repository adapters / Axios]
  REPO --> BE[Spring MVC backend]
  BE --> DB[(MongoDB)]
  BE --> S3[AWS S3]
  BE --> AI[DeepSeek API]
  BE --> TG[Telegram Bot API]
  BE --> MAIL[SMTP Gmail]
  BE --> EX[Express DOCX exporter]
  BE --> PD[Pandoc process]
```

Ba module có build riêng, không có root workspace script. Frontend dev/start dùng cổng 3000; exporter cố định 8000, JSON limit 50 MB. Docker backend expose 8080, build JAR với `-DskipTests`, runtime Java 17 chạy bằng user riêng. `application.yml` không ghi đè server port.

## 3. Backend và quan hệ feature

Root package là `com.wedu.exam_creation`; Maven group hiện là `com.wedu` theo [pom.xml](../backend/pom.xml). Kiến trúc phân lớp theo feature, dùng repository interfaces/adapters; không phải mọi feature có đủ các lớp.

- `controller`: HTTP binding/principal, gọi use case/service.
- `usecase`: nghiệp vụ, phối hợp các feature; một số `*Service` là facade liên feature.
- `domain/entity`, `domain/repository`: entity và repository contract; draft có thêm `domain/payload`.
- `infrastructure/document`, `mapper`, `repository`: Mongo document, MapStruct và MongoTemplate.
- `dto/request`, `dto/response`, `dto/mapper`: contract feature; `common/dto` dùng liên feature.
- `common/exception/GlobalExceptionHandler`: phần lớn lỗi trả `{message}` cùng status; bean validation trả map theo field. JWT filter tự tạo error response.

Constructor injection phổ biến; MapStruct dùng `componentModel = "spring"`, annotation processors nằm trong Maven; Lombok tạo accessor/constructor. Có chỗ inject implementation cụ thể như refresh-token service, nên không mô tả đây là Clean Architecture tuyệt đối hoặc tự đổi dependency ngoài phạm vi.

| Feature | Vai trò và dependency |
| --- | --- |
| `auth`, `security` | Đăng ký/đăng nhập/đổi mật khẩu, JWT, Google OAuth2; dùng user, refreshToken, passwordResetToken. |
| `user`, `admin` | Profile/avatar và role/khóa/xóa tài khoản; phối hợp S3, refresh token, Telegram theo nghiệp vụ. |
| `chapter`, `question` | Chương/bài/thống kê ngân hàng; persistence câu hỏi, chọn câu, phối hợp AI/Telegram. |
| `draft` | Nháp, chọn chương/bài, matrix/matrixDetails qua `DraftUtil`; dùng chapter service. |
| `exam` | Đọc draft theo owner, lấy chương/bài, gọi question service, lưu nhóm ID câu hỏi; chi tiết trả ảnh qua presigned URL. |
| `moderator`, `importer` | S3 list/content/approve/reject DOCX đã nối vào UI; câu hỏi AI có review/editor/regenerate qua ReviewPendingQuestionUsecase. Import vẫn gọi Pandoc và lưu chapter/question; importer không được refactor ngoài phạm vi đã duyệt. |
| `exporter` | ExamService kiểm tra owner/lấy đề; tải ảnh, chuẩn hóa payload rồi gọi Express. |
| `storage`, `ai`, `notification/telegram`, `mail` | Tích hợp S3, DeepSeek, Telegram và SMTP. |

## 4. MongoDB và invariant dữ liệu

`application.yml` dùng MongoDB SRV, database hiện là `test001`. Collection annotation: `Users`, `Chapters`, `Questions`, `Drafts`, `Exams`, `RefreshTokens`, `PasswordResetToken`. Repository dùng MongoTemplate/Criteria/Query/Update và một số bulk operations; không thấy SQL/JPA trong persistence hiện tại.

Chapter chứa lesson/bankStats; draft chứa chapter/lesson và ma trận; exam lưu cấu trúc và nhóm question ID, sau đó nạp nội dung qua question service. Question chứa template, variables math/image và options. Một số reference dùng `@Field(targetType = OBJECT_ID)`; giữ cách chuyển String/ObjectId hiện tại. Timestamp chủ yếu là `Instant`.

Draft/exam truy vấn theo cả ID và `userId`. Khi thêm endpoint, lấy identity từ principal và giữ owner filter. `MongoTransactionManager` cùng `@Transactional` xuất hiện trong auth/importer/exam và một số repository; cần MongoDB topology hỗ trợ transaction. Transaction MongoDB không rollback side effect S3/HTTP.

Phân biệt annotation với index thực trên DB: chưa thấy cấu hình bật tự tạo index. `QuestionDocument` khai báo unique compound index `(chapterId, lessonId)`; nếu tồn tại, nhiều câu hỏi cùng chương/bài có thể xung đột. Không tự đổi index trong tác vụ không liên quan.

## 5. Authentication và authorization

Đăng nhập thường dùng BCrypt. Backend phát access/refresh JWT với hai secret Base64 riêng; access có `sub`, `parentJti`, email/role; refresh có JTI. Metadata refresh token lưu MongoDB, refresh kiểm tra chữ ký và bản ghi phiên. Logout xóa refresh token, không blacklist access token. Đổi mật khẩu thu hồi các refresh token khác, giữ phiên hiện tại.

Backend nhận `Authorization: Bearer ...`; JWT filter xác minh, nạp user và kiểm tra enabled. `SecurityConstants.PUBLIC_PATHS` dùng chung cho config và filter. Admin controller yêu cầu `ADMIN`, moderator và list documents yêu cầu `MODERATOR`. Admin use case chấp nhận `ROLE_ADMIN`, `ROLE_MODERATOR`, `ROLE_TEACHER`; không tự suy ra role hierarchy.

Next API login/register lấy token qua backend Set-Cookie và đặt HttpOnly cookie `accessToken`/`refreshToken`. `frontend/proxy.ts` xác minh access JWT qua JOSE; token thiếu/hết hạn thì gọi `/auth/regenerate-access-token`, cập nhật request/response cookie, thêm `x-account-id`. Backend vẫn kiểm tra quyền. TTL cấu hình là access 5 phút, refresh 7 ngày.

Google OAuth2 có custom user service/success handler, nhưng handler dùng `access_token`/`refresh_token`, path/TTL khác, redirect hardcode `/dashboard`; handler không lưu refresh token qua service. Không coi luồng này đã đồng nhất với proxy hoặc được xác nhận hoạt động.

Reset password tạo token ngẫu nhiên 32 byte, lưu SHA-256 hash, hạn logic 15 phút, kiểm tra `used`, đổi mật khẩu rồi đánh dấu đã dùng; gửi link qua Gmail SMTP/STARTTLS cổng 587. TTL annotation `expiryDate + 10m` phục vụ cleanup nếu index tồn tại, không thay kiểm tra hạn logic. Reset hiện không gọi thu hồi refresh token.

## 6. Frontend và conventions

`app/(site)` chứa auth/profile/upload/exam và wizard generate; `app/api` là HTTP trung gian. Hook ở `presentation/hooks` gọi `presentation/services` với `/api/...`; route validate schema, đọc cookie, tạo repository/use case rồi gọi backend. Contract ở `domain/repositories`, types ở `domain/entities`. Schema và helper chuyển đổi ở `presentation/schemas`, `presentation/utils`.

React Query xử lý server state; `app/layout.tsx` dùng `provider/QueryProvider.tsx` và hydration. Có provider khác trong `app/providers.tsx`; kiểm tra import trước khi dùng. Giữ query keys nhất quán giữa prefetch/read/invalidate. Có service/helper cũ hoặc trùng vai trò; chọn theo call site thực tế.

TypeScript strict; alias `@/*` trỏ root frontend. ESLint dùng Next core-web-vitals/TypeScript và unused-imports. Unicorn có dependency nhưng chưa được bật trong config. Không thấy Prettier/Checkstyle config. Theo style lân cận: TypeScript hai spaces, Java bốn; PascalCase class/component, camelCase hàm; `I*Repository`, `*RepositoryImpl`, `*Usecase`, `*DTO`. Exporter dùng type-only imports khi cần và đuôi `.js` cho ESM.

KaTeX hiển thị công thức. Template `<math_N>`/`<img_N>` cùng variables map là contract xuyên importer, UI và exporter; giữ tên/format hoặc cập nhật đồng bộ tất cả bên.

## 7. S3, import, AI và export

- **S3:** [S3Service](../backend/src/main/java/com/wedu/exam_creation/storage/service/S3Service.java) tách uploadImageFile (JPEG/PNG, UUID, avatar 5 MiB) và updateDocumentFile (DOCX ZIP entries, key email-PascalCase filename, 50 MiB). Từ 2026-10-25, uploadUniqueDocumentFile dùng conditional PUT `If-None-Match: *`, thử hậu tố `(n)` khi trùng; chống ghi đè tại S3 kể cả nhiều instance, không cần khóa trong JVM hoặc schema MongoDB. POST `/storage/question-file` lưu `question-files/<subject>/...` và trả key thực tế; GET `/moderator/question-files` list tất cả trang và tạo attachment download URL 60 phút qua ModeratorUsecase. Next `/api/moderator/question-files` no-store và UI `/moderator/question-files` xử lý loading/empty/error/download. UI upload ghi50 MB và StorageService typed string; duyệt/từ chối tệp đã có nhưng không có submission state/audit trong database. [Luồng đầy đủ](business-flows.md#5-upload-docx-danh-sách-file-và-kiểm-duyệt).
- **Import:** `/moderator/parse` chạy executable `pandoc` trên PATH, ghi workspace `static/uploads/pandoc_<uuid>`, chuyển DOCX thành JSON AST, extract media lên S3 `media/`, parse rồi lưu MongoDB. Code dọn workspace. Docker runtime chưa cài Pandoc hoặc chuẩn bị thư mục ghi này.
- **Sinh đề:** chọn ngẫu nhiên theo lesson, dạng bài, độ khó, learning outcome, loại câu; loại câu đã chọn khỏi pool tránh lặp. Khi thiếu, trả thông tin thiếu; chỉ `accountType == "PLUS"` gọi AI bù. Câu AI được lưu và Telegram báo cần review; QuestionDocument.status lưu PENDING_REVIEW cho AI, APPROVED cho parse; chưa có bộ lọc approved trong luồng chọn này.
- **DeepSeek:** RestClient gọi `/chat/completions`, model cấu hình `deepseek-flash`, yêu cầu JSON object, parse `choices[0].message.content`. Property timeout 30 giây chưa nối vào HTTP client. Kết quả được gán theo thứ tự/số lượng request; cần giữ hoặc kiểm tra contract đó khi thay đổi.
- **Telegram:** RestTemplate gửi thông báo câu AI và lỗi xóa ảnh qua hai bot; HTTP đồng bộ, không thấy queue/outbox.
- **Export:** backend lấy đề theo owner, tải ảnh presigned song song thành Base64, nhóm/sắp loại câu rồi POST JSON. URL ghép bằng `EXPRESS_EXPORTER_URL + "exam"`, nên base cần `/exporter/` và dấu slash cuối theo route hiện tại. Express nhận `POST /exporter/exam`; builders tạo DOCX; LaTeX → MathJax MathML → OMML; JSZip sửa `word/document.xml`. Giữ contract Java/TypeScript `examName`, `questionsSorted`, `imageCache`. Express hiện không có authentication middleware.

## 8. Lệnh và yêu cầu môi trường

Chạy trong từng module; npm có lockfile riêng, không có root build script.

| Module | Install/run | Build/check |
| --- | --- | --- |
| Frontend | `npm ci`; `npm run dev` | `npm run build`; `npm run lint`; `npm start` phục vụ production build |
| Backend Windows | `./mvnw.cmd spring-boot:run` | `./mvnw.cmd test`; `./mvnw.cmd clean package`; lọc test: `./mvnw.cmd -Dtest=UserUsecaseTest test` |
| Backend Unix | `./mvnw spring-boot:run` | `./mvnw test`; `./mvnw clean package` |
| Exporter | `npm ci`; `npm run dev` | `npm run build`; `npm start` cần `dist/app.js` nhưng `outDir` đang comment |

Backend tests dùng JUnit Jupiter, Mockito, AssertJ, `@WebMvcTest`/MockMvc và context test `@SpringBootTest`. Test đặt ở `src/test/java`, tên `*Test.java`. Chưa có coverage threshold hoặc lint command backend/exporter. Frontend chưa có test script. Trong `exporter-service`, `npm test` chạy test TypeScript bằng `node:test` qua tsx và kiểm tra DOCX trong bộ nhớ. [Lệnh và kết quả kiểm tra](current-status.md).

Backend cần biến môi trường theo `application.yml`: MongoDB, Google OAuth, JWT, AWS, DeepSeek, Telegram, SMTP, `FRONTEND_URL`, `EXPRESS_EXPORTER_URL`. Chỉ ghi tên biến, không ghi giá trị secrets. Chưa thấy cơ chế Spring nạp `.env`; cung cấp qua môi trường/IDE/deployment. Frontend repository chọn `NEXT_PUBLIC_BACKEND_DEV_URL`/`NEXT_PUBLIC_BACKEND_PROD_URL`; proxy dùng `BACKEND_URL` và server-only `JWT_ACCESS_SECRET`, phải đồng bộ với backend.

## 9. Các điểm cần xác minh khi sửa tiếp

Quan sát tĩnh, chưa phải kết quả chạy thử: exporter build/start lệch output; Zod chưa là dependency trực tiếp; OAuth cookie/refresh lệch luồng thường; DOCX upload frontend còn lệch kiểu trả về/nhãn dung lượng; Pandoc thiếu trong Docker runtime; AI timeout chưa nối; unique question index cần đối chiếu DB. Backend dùng lẫn namespace Jackson `com.fasterxml.jackson` và `tools.jackson`; kiểm tra dependency/type thực tế khi thêm mapper/import.

Next login/register đặt cookie `secure: false`, còn proxy refresh phụ thuộc production. SSR profile prefetch dùng key `user-profile` nhưng `useAuth` dùng `user`; service ở layout dùng Axios URL tương đối, không tự chuyển server cookie. Helper `frontend/services/userService.ts` gọi `/api/auth/me`, trong khi profile route hiện là `/api/user/me`. Kiểm tra call site trước khi lấy làm mẫu. Các điểm này được ghi nhận, không sửa source hoặc kiến trúc trong lần cập nhật tài liệu.

## 10. Trust boundaries và workflow

Browser gọi Next API với HttpOnly cookies; Next server đổi cookie thành Bearer để gọi Spring. Shared access secret cho phép proxy verify JWT, nhưng identity/quyền cuối cùng do Spring principal/user DB và owner query xác định. `x-account-id` dùng tại layout, không thay backend authorization. Express chỉ nhận payload render, chưa có auth middleware riêng trong entry point; chính sách network production là **unknown**.

Google OAuth là nhánh **partial**, tạo thêm role `ROLE_USER` ngoài các role admin use case chấp nhận; accountType chưa set khi create, cookie snake_case và redirect khác local flow. Không xem OAuth hoặc quyền ADMIN kiêm MODERATOR là hoàn thiện. Nguồn: [CustomOAuth2UserService.loadUser](../backend/src/main/java/com/wedu/exam_creation/security/infrastructure/service/CustomOAuth2UserService.java), [OAuth handler](../backend/src/main/java/com/wedu/exam_creation/security/infrastructure/handler/OAuth2AuthenticationSuccessHandler.java), [SecurityConstants](../backend/src/main/java/com/wedu/exam_creation/security/constant/SecurityConstants.java).

Moderator đã có list/content/approve/reject DOCX qua S3 và workflow kiểm duyệt câu hỏi AI với snapshot/revision trong QuestionsReview. Tệp S3 không có persisted submission/audit; đây là giới hạn riêng với workflow câu hỏi. Payment có backend/frontend, PaymentOrders/PaymentEmails, signed IPN/querydr/Return và transaction cấp PLUS/outbox. Mongo transaction của import/exam không rollback các side effects HTTP/S3 đã gửi. Bằng chứng: [ModeratorUsecase](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java), [ReviewPendingQuestionUsecase](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecase.java), [PaymentUsecase](../backend/src/main/java/com/wedu/exam_creation/payment/usecase/PaymentUsecase.java).

```mermaid
sequenceDiagram
  participant Browser
  participant Next as Next API/proxy
  participant Spring as Spring backend
  participant Mongo as MongoDB
  Browser->>Next: login payload
  Next->>Spring: POST /auth/login
  Spring->>Mongo: find user / save refresh metadata
  Spring-->>Next: user + Set-Cookie
  Next-->>Browser: user + HttpOnly cookies
  Browser->>Next: protected API with cookies
  Note over Next: Verify JWT, refresh if needed
  Next->>Spring: API + Bearer access token
  Spring->>Mongo: load user, owner-filter query
  Spring-->>Next: DTO
  Next-->>Browser: JSON
```

### Cập nhật moderator và ranh giới snapshot 24/10

Login/root chuyển ROLE_MODERATOR tới `/moderator/question-files`; layout kiểm tra role để hiển thị trang, backend @PreAuthorize mới là authorization thực. Files UI có list/download/refetch, hai trang review/question-bank là placeholders. Logout/login cancel và clear QueryClient, login seed key user; không đồng nghĩa đã sửa avatar hook new QueryClient/key user-profile. Parse multipart nhận file mới, chưa lấy lại S3 object theo key. Các route cũ `/storage/documents`, `/storage/question-bank`, `/api/storage/question-bank` không còn trong declaration; dùng [API catalogue](api-reference.md) mới.

Nguồn: [ModeratorController](../backend/src/main/java/com/wedu/exam_creation/moderator/controller/ModeratorController.java), [ModeratorUsecase](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java), [StorageController](../backend/src/main/java/com/wedu/exam_creation/storage/controller/StorageController.java), [moderator layout](../frontend/app/(site)/moderator/layout.tsx), [useLogin](../frontend/presentation/hooks/Auth/useLogin.ts), [useNavBar](../frontend/presentation/hooks/layout/useNavBar.ts).
## 11. Bằng chứng source theo kết luận

| Mục/chủ đề | File hoặc symbol xác minh |
| --- | --- |
| 1–2: stack, entry, ports/build | [frontend manifest](../frontend/package.json), [backend pom](../backend/pom.xml), [wrapper](../backend/.mvn/wrapper/maven-wrapper.properties), [Dockerfile](../backend/Dockerfile), [exporter manifest](../exporter-service/package.json), [app.ts](../exporter-service/src/app.ts) |
| 3: phân lớp/DI/mappers/errors | [UserUsecase](../backend/src/main/java/com/wedu/exam_creation/user/usecase/UserUsecase.java), [UserService](../backend/src/main/java/com/wedu/exam_creation/user/usecase/UserService.java), [IUserRepository](../backend/src/main/java/com/wedu/exam_creation/user/domain/repository/IUserRepository.java), [UserMapper](../backend/src/main/java/com/wedu/exam_creation/user/infrastructure/mapper/UserMapper.java), [GlobalExceptionHandler](../backend/src/main/java/com/wedu/exam_creation/common/exception/GlobalExceptionHandler.java); toàn bộ feature trong module-map |
| 4: schema/owner/transaction | [MongoConfig](../backend/src/main/java/com/wedu/exam_creation/config/MongoConfig.java), [DraftRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/draft/infrastructure/repository/DraftRepositoryImpl.java), [ExamRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/repository/ExamRepositoryImpl.java), [QuestionDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/QuestionDocument.java); toàn bộ fields trong database-schema |
| 5: JWT/filter/refresh/password | [SecurityConfig](../backend/src/main/java/com/wedu/exam_creation/config/SecurityConfig.java), [JwtAuthenticationFilter](../backend/src/main/java/com/wedu/exam_creation/security/infrastructure/filter/JwtAuthenticationFilter.java), [JwtTokenProvider](../backend/src/main/java/com/wedu/exam_creation/security/infrastructure/provider/JwtTokenProvider.java), [AuthUsecase](../backend/src/main/java/com/wedu/exam_creation/auth/usecase/AuthUsecase.java), [AuthController](../backend/src/main/java/com/wedu/exam_creation/auth/controller/AuthController.java), [AppConfig](../backend/src/main/java/com/wedu/exam_creation/config/AppConfig.java), [PasswordResetTokenUsecase](../backend/src/main/java/com/wedu/exam_creation/passwordResetToken/usecase/PasswordResetTokenUsecase.java) |
| 5–6: Next BFF/proxy/hydration/cache | [proxy](../frontend/proxy.ts), [login route](../frontend/app/api/auth/login/route.ts), [AuthRepositoryImpl](../frontend/infrastructure/repositories/AuthRepositoryImpl.ts), [layout](../frontend/app/layout.tsx), [QueryProvider](../frontend/provider/QueryProvider.tsx), [useAuth](../frontend/presentation/hooks/Auth/useAuth.ts), [ESLint](../frontend/eslint.config.mjs), [tsconfig](../frontend/tsconfig.json) |
| 7: S3/MIME/URLs | [S3Config](../backend/src/main/java/com/wedu/exam_creation/config/S3Config.java), [S3Service](../backend/src/main/java/com/wedu/exam_creation/storage/service/S3Service.java), [StorageController](../backend/src/main/java/com/wedu/exam_creation/storage/controller/StorageController.java), [Next image config](../frontend/next.config.ts) |
| 7: import/chapter merge | [PandocConverter.parse](../backend/src/main/java/com/wedu/exam_creation/importer/infrastructure/pandoc/PandocConverter.java), [ImporterService.parseDocument](../backend/src/main/java/com/wedu/exam_creation/importer/service/ImporterService.java), [ChapterRepositoryImpl.saveChapter](../backend/src/main/java/com/wedu/exam_creation/chapter/infrastructure/repository/ChapterRepositoryImpl.java) |
| 7: draft/AI/exam | [DraftUtil](../backend/src/main/java/com/wedu/exam_creation/draft/usecase/util/DraftUtil.java), [ExamUsecase](../backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamUsecase.java), [QuestionService](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java), [AIQuestionGenerationService](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIQuestionGenerationService.java), [DeepSeekProperties](../backend/src/main/java/com/wedu/exam_creation/ai/properties/DeepSeekProperties.java) |
| 7: Telegram/SMTP | [TelegramNotificationService](../backend/src/main/java/com/wedu/exam_creation/notification/telegram/TelegramNotificationService.java), [MailService](../backend/src/main/java/com/wedu/exam_creation/mail/service/MailService.java) |
| 7: export/images/OMML/ZIP | [ExporterUsecase](../backend/src/main/java/com/wedu/exam_creation/exporter/usecase/ExporterUsecase.java), [Java WordPayloadRequestDTO](../backend/src/main/java/com/wedu/exam_creation/exporter/dto/request/WordPayloadRequestDTO.java), [TS WordPayloadRequestDTO](../exporter-service/src/routes/exporter/dto/request/WordPayloadRequestDTO.ts), [GenerateWordFileUsecase](../exporter-service/src/routes/exporter/usecase/generateWordFile.ts), [latexToOmml](../exporter-service/src/routes/exporter/infrastructure/converter/latexToOmml.ts) |
| 8–9: config/caveats | [application.yml](../backend/src/main/resources/application.yml), [exporter tsconfig](../exporter-service/tsconfig.json), [frontend UserService](../frontend/presentation/services/UserService.ts), [legacy helper](../frontend/services/userService.ts); từng finding được dẫn chứng trong current-status |

## Ranh giới preview DOCX — 2026-10-25

Preview chỉ đọc đi qua UI → hook → ModeratorService → Next GET content → frontend usecase/port/adapter → Spring moderator usecase → S3Service → S3. Backend kiểm ROLE_MODERATOR/prefix/key/extension; binary đi qua server, không cần CORS S3 và không đưa token vào browser request tới S3. Không dùng importer/Pandoc hoặc ghi database.

[useQuestionFilePreview](../frontend/presentation/hooks/Moderator/useQuestionFilePreview.ts) import động docx-preview, render vào container rời rồi gắn vào [dialog iframe](../frontend/presentation/components/Moderator/QuestionFilePreviewDialog.tsx). Iframe sandbox chỉ allow-same-origin để parent gắn DOM, không allow-scripts; CSP default-src none, chỉ inline CSS và ảnh/font data URI. Tắt altChunks, bỏ href liên kết, chặn tài nguyên ngoài bằng CSP. Đóng/unmount hủy request và bỏ render cũ; không có editor/save.

## Backend đọc DOCX cho preview — 2026-10-25

[ModeratorController.getQuestionFileContent](../backend/src/main/java/com/wedu/exam_creation/moderator/controller/ModeratorController.java) → ModeratorUsecase.getQuestionFileContent → S3Service.readDocumentFile → S3Client.getObjectAsBytes. Backend quyết định quyền MODERATOR, kiểm prefix/key/.docx rồi trả binary no-store. Storage giữ ranh giới AWS; không gọi importer/Pandoc hoặc ghi database. validateQuestionFileKey được dùng chung với xóa, giữ nguyên điều kiện xóa. [API](api-reference.md).

## Backend payment boundaries — 2026-11-05

PaymentController → PaymentUsecase → IPaymentRepository/PaymentRepositoryImpl; VnpayGateway signs checkout, verifies IPN/Return HMAC and queries VNPay via RestClient. Controller is thin; HTTP DTOs, entities and Mongo documents are separate, with PaymentMapper. UserService.grantPaidPlus links entitlement and MailService sends durable outbox results.

PaymentUsecase shares process/TransactionTemplate across verified sources, retries transient transaction conflicts up to3, and never holds a transaction during VNPay HTTP/SMTP. Conditional order revision plus outbox identity prevent duplicate entitlement/email. ServiceUnavailableException is mapped by GlobalExceptionHandler to safe503/code/Retry-After30. IPN alone is public; Return API is JWT teacher/owner protected. Receipts/provider payloads/secrets are not logged. [Controller](../backend/src/main/java/com/wedu/exam_creation/payment/controller/PaymentController.java), [gateway](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/VnpayGateway.java).

## Frontend payment boundaries — 2026-11-06

Bill renders UI; usePayment owns popup/storage/query/reconciliation state. PaymentService → Next handlePayment → frontend PaymentUsecase → IPaymentRepository/PaymentRepositoryImpl → backend API. PaymentReturnParameters keeps URL key pairs intact for duplicate rejection. BFF bounds/validates requests, keeps bearer tokens server-side and masks provider failures. Backend alone validates signatures and grants PLUS.

BillingLayout reuses Navbar. useNavBar offers upgrade only to ROLE_TEACHER; backend remains authority. next.config rewrites exact /payment/vnpay/ipn to BACKEND_URL; proxy bypasses JWT only for that exact GET, preserving protection for adjacent routes and private APIs. Return receipt lives only in a hook ref; React Query caches only server-returned state and protects SUCCEEDED from stale downgrade. Matching backend payment endpoints are already available in main through PR #131; this frontend commit adds the UI and BFF on that updated base. [Service](../frontend/presentation/services/PaymentService.ts), [adapter](../frontend/infrastructure/repositories/PaymentRepositoryImpl.ts).

## ADMIN transaction lookup boundary — 2026-11-08

ADMIN UI → hook/service → authenticated BFF → frontend usecase/repository → AdminTransactionController/Usecase → IPaymentRepository → MongoDB PaymentOrders. Chỉ đọc, không gateway HTTP và không sửa entitlement. Không còn UI/API tra cứu trực tiếp VNPay. Backend giữ ROLE_ADMIN. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md).
