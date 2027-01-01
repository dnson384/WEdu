# Bản đồ module, symbols và API

## Sinh câu hỏi thiếu chunk/parallel/regenerate — 2027-01-01

`QuestionService.generateExamQuestions` (PLUS thiếu câu) → `AiAgentQuestionGenerationAdapter.generateQuestions` (connect 5s/read `ai.agent.timeout-seconds=300`) → `POST /ai/generate-missing-question` → [routes/ai.py](../ai-agent-service/app/api/routes/ai.py).create_ai_router → [GenerateMissingQuestionUsecase.execute](../ai-agent-service/app/usecases/generation/generate_missing_question.py) (`CHUNK_SIZE=5`, `resolve_chunk_workers` `(3, 5, 7, 10)`, `_run_chunk` regen riêng slot, call cap động, wall/min-call guard, lock chống trùng cross-chunk) → [DeepSeekProvider.generate_chunk/solve_candidates](../ai-agent-service/app/usecases/generation/services/provider.py) (`MAX_TOKENS=12288`, timeout per-call cap theo remaining) + [validation.py](../ai-agent-service/app/usecases/generation/services/validation.py) + [normalization.py](../ai-agent-service/app/usecases/generation/services/normalization.py). DTO/schema giữ nguyên tại [dto/generate_missing_question.py](../ai-agent-service/app/usecases/generation/dto/generate_missing_question.py)/[api/schemas](../ai-agent-service/app/api/schemas/generate_missing_question.py); state tại [services/state.py](../ai-agent-service/app/usecases/generation/services/state.py) (`QuestionChunk`, `ChunkResult`), protocol/usage tại [services/llm.py](../ai-agent-service/app/usecases/generation/services/llm.py) (`LLMProvider.generate_chunk`/`solve_candidates`, `LLMUsage`). Cấu hình mới trong [settings.py](../ai-agent-service/app/config/settings.py): `question_timeout_seconds=120`, `question_batch_timeout_seconds=285`, `question_min_call_seconds=45`, `question_max_regen_rounds=3`, `question_max_total_llm_calls=None` (env `AI_AGENT_QUESTION_*`); legacy `AI_AGENT_TIMEOUT_SECONDS`/`AI_AGENT_MAX_REGEN_ROUNDS`/`AI_AGENT_MAX_TOTAL_LLM_CALLS` giữ trong `Settings`. Backend log lỗi an toàn dùng chung [AiAgentErrorBodyFormatter](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentErrorBodyFormatter.java) cho cả [AiAgentQuestionGenerationAdapter](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentQuestionGenerationAdapter.java) và [AiAgentAnswerGenerationAdapter](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentAnswerGenerationAdapter.java). Frontend timeout: [ExamsRepositoryImpl.generateExam](../frontend/infrastructure/repositories/ExamsRepositoryImpl.ts) Axios `350000`ms và [route Next](<../frontend/app/api/exam/generate/[draftId]/route.ts>) `maxDuration=360`. Không đổi persistence/transaction/Telegram của `QuestionService`; vẫn fail-fast `502`, không partial. [Contract](../ai-agent-service/docs/contracts/generate-missing-question.md), [inventory](source-catalog.md#sinh-câu-hỏi-thiếu-chunkparallelregenerate--2027-01-01).

## Dọn `AIAnswerGenerationService.generate` — 2026-12-31

`AIAnswerGenerationService` hiện chỉ còn `request()` dùng chung bởi `AIShortAnswerGradingService.grade`; `generate()` đã xóa (không còn caller production từ khi chuyển sang `AiAgentAnswerGenerationAdapter.generateAnswers`). `AIQuestionGenerationService.generateQuestions` vẫn được `ReviewPendingQuestionUsecase.reject` gọi cho luồng moderator sinh lại câu chờ duyệt. Các mục lịch sử dưới đây ghi `AIAnswerGenerationService.generate` tại thời điểm đó. [Inventory](source-catalog.md#dọn-aianswergenerationservicegenerate--2026-12-31).

## Tối ưu batch sinh đáp án: chunk 5 câu và trần 100 lệnh hỏi — 2026-12-29

FE trần 100 lệnh hỏi tổng đề: `presentation/schemas/draft.schema.ts`, `presentation/schemas/generate.schema.ts`, `presentation/hooks/Generate/Child/useExamStructure.ts`, `useAlreadyStructure.ts`; BFF `infrastructure/repositories/PracticeRepositoryImpl.ts` Axios `350000`ms. BE trần 100: [DraftUsecase.createDraft](../backend/src/main/java/com/wedu/exam_creation/draft/usecase/DraftUsecase.java), [ExamUsecase.generateExam](../backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamUsecase.java); [PracticeSubmissionService](../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionService.java) `REQUEST_NANOS=340s`/`ANSWER_NANOS=300s`; [PracticeRepositoryImpl.claimAnswer](../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImpl.java) lease `360s`; [application.yml](../backend/src/main/resources/application.yml) `ai.agent.answer-timeout-seconds: 300`. Agent: [dto/generate_answers.py](../ai-agent-service/app/usecases/answer/dto/generate_answers.py) `GenerateAnswersRequest` (`min_length=1`), `AnswerMissingDTO`, `GenerateAnswersResponse.missing`; [settings.py](../ai-agent-service/app/config/settings.py) `120`/`285`/`45`, `answer_max_regen_rounds=3` (env `AI_AGENT_ANSWER_MAX_REGEN_ROUNDS`), bỏ `AI_AGENT_ANSWER_MAX_WORKERS`; [generate_answers.py](../ai-agent-service/app/usecases/answer/generate_answers.py) `CHUNK_SIZE=5`, `resolve_chunk_workers`, `_run_chunk` (3 vòng regen riêng/câu, reason cụ thể cuối cùng), partial `200`; [provider.py](../ai-agent-service/app/usecases/answer/services/provider.py) `AnswerDeepSeekProvider.generate_chunk`, `MAX_TOKENS=12288`; [routes/ai.py](../ai-agent-service/app/api/routes/ai.py) wire settings. Backend: [AiAgentAnswerMissingDTO.java](../backend/src/main/java/com/wedu/exam_creation/ai/dto/AiAgentAnswerMissingDTO.java), [AiAgentAnswerGenerationResultDTO.java](../backend/src/main/java/com/wedu/exam_creation/ai/dto/AiAgentAnswerGenerationResultDTO.java) (`missing`) và `PracticeSubmissionService.generateBatch` lưu partial / `ANSWER_GENERATION_INCOMPLETE`. [Inventory](source-catalog.md#tối-ưu-batch-sinh-đáp-án-chunk-5-câu-trần-100-lệnh-hỏi-và-partial-retry-b2--2026-12-29--2026-12-30), [contract](../ai-agent-service/docs/contracts/generate-answers.md).

## Chuyển sinh đáp án sang ai-agent-service — 2026-12-28

Backend submit/retry: `PracticeController` → `PracticeUsecase` → [PracticeSubmissionService](../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionService.java).resolve/generateBatch/buildRequests → [AiAgentAnswerGenerationAdapter.generateAnswers](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiAgentAnswerGenerationAdapter.java) (`ai.agent.answer-timeout-seconds`, header `X-Internal-Api-Key`) + `AiUsageService.begin/complete` (1 lần/batch) + `AIImageService.dataUrl` → `POST /ai/generate-answers` → [app/main.py](../ai-agent-service/app/main.py) (`answer_provider` DI) → [app/api/routes/ai.py](../ai-agent-service/app/api/routes/ai.py) → [GenerateAnswersUsecase.execute](../ai-agent-service/app/usecases/answer/generate_answers.py) → [AnswerDeepSeekProvider](../ai-agent-service/app/usecases/answer/services/provider.py) + [validation](../ai-agent-service/app/usecases/answer/services/validation.py) + `LLMUsage.merge`. Kết quả qua `PracticeRules.validateGeneratedAnswer` → `IPracticeRepository.finishAnswer` → `PracticeGradingService.grade` → `finishAttempt`. `AIShortAnswerGradingService` giữ `AIAnswerGenerationService.request()`. [Inventory](source-catalog.md#chuyển-sinh-đáp-án-sang-ai-agent-service--2026-12-28), [contract](../ai-agent-service/docs/contracts/generate-answers.md).

## ai-agent-service: endpoint sinh câu thiếu / agent verify — 2026-12-25

Backend `QuestionService.generateExamQuestions` (PLUS, thiếu câu) → `AiUsageService.begin` → `AiAgentQuestionGenerationAdapter.generateQuestions` (`X-Internal-Api-Key`, timeout) → `POST /ai/generate-missing-question` → [app/main.py](../ai-agent-service/app/main.py).create_app → [app/api/routes/ai.py](../ai-agent-service/app/api/routes/ai.py).create_ai_router → [app/api/dependencies/auth.py](../ai-agent-service/app/api/dependencies/auth.py).require_internal_api_key → [app/usecases/generation/generate_missing_question.py](../ai-agent-service/app/usecases/generation/generate_missing_question.py).GenerateMissingQuestionUsecase.execute (orchestrator). Usecase dùng `services/{normalization,validation,policy,state,llm,provider}.py` để generate/check trùng template+variables/blind-solve/regenerate-câu-lỗi và trả `questions + usage` tổng hợp; fail-fast 502 khi cạn vòng. DTO tại [app/usecases/generation/dto/generate_missing_question.py](../ai-agent-service/app/usecases/generation/dto/generate_missing_question.py) (re-export [api/schemas](../ai-agent-service/app/api/schemas/generate_missing_question.py)); config [app/config/settings.py](../ai-agent-service/app/config/settings.py). Java nhận kết quả → `AiUsageService.complete` → `validateGeneratedQuestions` → lưu `PENDING_REVIEW`/review/Telegram như cũ. `GET /health` không auth. [Contract](../ai-agent-service/docs/contracts/generate-missing-question.md).

## Chấm điểm theo tỷ lệ định dạng 45/40/15 — 2026-12-21

PracticeSubmissionService và PracticeJobs → PracticeGradingService.grade → [PracticeRules.grade](../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeRules.java) → [MatrixAllocation.pointsForType](../backend/src/main/java/com/wedu/exam_creation/common/util/MatrixAllocation.java). Cùng tỷ lệ TYPE_RATIOS được thuật toán phân bổ đề và điểm tối đa từng định dạng sử dụng. Score.maximum và Score.earned tiếp tục lấy từ kết quả backend.

## Phân bổ lệnh hỏi khi tạo đề — 2026-12-21

DraftUsecase.generateMatrix → [DraftUtil](../backend/src/main/java/com/wedu/exam_creation/draft/usecase/util/DraftUtil.java).generateMatrix → [MatrixAllocation](../backend/src/main/java/com/wedu/exam_creation/common/util/MatrixAllocation.java).allocate. DraftUsecase.generateMatrixDetails kiểm tra quota trước, tổng ô đặc tả sau. [ExamUsecase](../backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamUsecase.java).generateExam → MatrixAllocation.validateMatrix → QuestionService.generateExamQuestions (limit và missingCount là số câu) → đối soát ID/nhóm → ExamPersistenceService.save. [questionCommandCount](../frontend/presentation/utils/questionCommandCount.ts) dùng chung ở transformMatrixToUI/transformMatrixDetailsToUI. Hook useSelectLessonPage sinh lại khi tiếp tục từ chương cuối để nháp cũ có đường chuyển sang phân bổ mới. [MatrixExportData](../exporter-service/src/routes/exporter/usecase/util/MatrixExportData.ts).prepareMatrixExport tính totalCommands và nhóm số lệnh hỏi.

## Đồng bộ hết hạn PLUS — 2026-12-20

UserJobs.expirePlusAccounts → IUserRepository.expirePlusAccounts(Instant) → UserRepositoryImpl.expirePlusAccounts → MongoTemplate.updateMulti(Users). UserIndexConfig.indexes → compound index accountType/plusExpiresAt. Job dùng Clock hiện có; PlusEntitlement.effectiveType vẫn bảo vệ quyền ở ranh giới đọc DTO. [Schema](database-schema.md#usersaccounttype-hết-hạn-plus--2026-12-20).

## Practice storage — 2026-12-20

PracticeController → PracticeUsecase → PracticeSubmissionService → IPracticeRepository/PracticeRepositoryImpl → ExamAttemptDocument, QuestionAnswerDocument. PracticeRules.grade trả Result gồm tổng/chi tiết; PracticeRepositoryImpl.finishAttempt ghi trực tiếp ExamAttemptDocument.result. AnswerReviewUsecase → QuestionService.findPracticeByIds + reviseAnswer(updatedAt). PracticeJobs.gradeAttempts → scheduleRegrade → claimAttempt → PracticeGradingService.grade → finishAttempt. Frontend PracticeService/useAnswerReview/useAnswerEditor gửi updatedAt; AttemptResult page đọc result.scores, không còn bảng lịch sử cập nhật điểm. [API](api-reference.md#contract-practice--2026-12-20), [inventory](source-catalog.md#practice-storage--2026-12-20).

## Model ma trận dùng chung — 2026-12-02

LessonDraftEntity/LessonExamEntity → common/domain/entity/MatrixItemEntity, MatrixDetailItemEntity; LessonDraftDocument/LessonExamDocument → common/infrastructure/document/MatrixItemDocument, MatrixDetailItemDocument. UpdateMatrixPayload/UpdateMatrixDetailsPayload và DraftDTOMapper dùng entity common. DraftMapper/ExamMapper và ExamCommonDraftDTOMapper giữ method hiện có; MapStruct sinh mapping nested sang kiểu common. [Inventory](source-catalog.md#backend-common).

## Chuẩn hóa email đầu vào và OTP email — 2026-12-02

Frontend auth.schema.ts:normalizedEmail → LoginPayload/RegisterPayload. Backend NewUserRequestDTO.setEmail/LoginUserRequestDTO.setEmail → EmailNormalizer; AuthUsecase.login → UserService.findByEmail. VerificationRepositoryImpl.reserveEmail → OtpRateLimitDocument.email. Không route mới.

## Upload nhiều file — 2026-11-29

UploadToQuestionBank → useUploadToQuestionBank → createUploadEntries/uploadQuestionBankFiles → StorageService.uploadFileToQuestionBank → BFF/backend một file như cũ. QuestionBankUploadList là component danh sách trạng thái/xóa dùng riêng cho presentation; validation và queue nằm ở presentation/utils/questionBankUpload.ts. Không thêm route/DTO/model. [Symbols/files/validation](multi-file-upload-report.md).

## Call chain chấm trả lời ngắn — 2026-12-01

PracticeSubmissionService.process và PracticeJobs.gradeAttempts → PracticeGradingService.grade → AIShortAnswerGradingService.grade → AIAnswerGenerationService.request (provider JSON/ảnh/usage/budget dùng chung) → AIShortAnswerGradeDTO → IPracticeRepository.saveShortAnswerEvaluations → PracticeRules.grade. GradeShortAnswerRequestDTO gồm GenerateAnswerRequestDTO question, AIAnswerResponseDTO reference, official và response. PracticeRules.shortAnswerFingerprint dùng question/response/answerId/revision/approved/reference; graderVersion gồm prompt version+model. Không đổi route; claim worker360s, timeout từng AI45s và tổng tối đa300s. [Inventory](short-answer-ai-grading-report.md).

## Modal trên preview và handoff bắt đầu — 2026-12-01

PracticeEntry → usePracticeEntry.openConfirmation → PracticeStartDialog. closeConfirmation chỉ đóng UI. confirmStart ghi QueryClient key [practice-start-confirmed,user.id,examId]=true rồi router.push practice, chống gọi lặp. usePractice đọc marker một lần khi khởi tạo started, vẫn kiểm data/pending/error/reasons; version lấy cùng snapshot, effect removeQueries exact key. Không dùng URL flag/persistence mới; direct entry giữ modal fallback. [Inventory](practice-preview-confirmation-report.md).

## Luồng xác nhận bắt đầu practice — 2026-12-01

PracticePage → usePractice.needsStartConfirmation → PracticeStartDialog(onConfirm=start,onCancel=cancelStart). Dialog mount showModal/focus Không; Có chụp version rồi setStarted để render bài/tracker; Không/Escape router.replace về chi tiết đề. Guard thuộc hook, UI modal thuộc component; prepare/query và submit giữ nguyên. [Inventory](practice-start-confirmation-report.md).

## Presentation lịch sử làm đề — 2026-11-30

HistoryPage → useAttemptHistory → practiceService.history; page render AttemptHistoryCard theo AttemptSummary. Card dùng practiceStatus và formatPracticePoints hiện có; PracticeShell wide dùng chung với trang làm/kết quả. Hook trả page/totalPages/canPrevious/canNext/previousPage/nextPage thay setPage cho caller duy nhất, guard pagination khi fetching. Giữ owner/exam/page query key, API và filter. [Inventory](attempt-history-ui-report.md).

## Điểm vào làm bài từ chi tiết đề — 2026-11-30

Exam page sidebar → PracticeEntry → usePracticeEntry → practiceService.prepare. Hook giữ useAuth/useQuery, query key [practice,user.id,examId], teacher/ID guard và retry/refetchOnWindowFocus=false. Component render pending/error/reasons/ready và link practice/history, không giữ data fetching. Card độc lập với thao tác xuất/xóa; không đổi route/service/DTO. [Inventory](practice-entry-ui-report.md).

## Feedback phương án trong kết quả — 2026-11-30

AttemptResultQuestion → questionAnswerFeedback(item) → PracticeQuestion(feedback?) → PracticeAnswerOption(feedback?). Helper QuestionAnswerFeedback chứa choice/statements/text; chỉ derive feedback hiển thị từ snapshot đã chấm. answerFeedbackStyles trong resultPresentation dùng chung cho radio/input, palette correct rollback emerald. Không truyền feedback ở trang làm bài/moderator nên giữ default controls. [Inventory/tests](answer-selection-feedback-report.md).

## Presentation kết quả và tracker chung — 2026-11-30

ResultPage → useAttemptResult → attemptResultSummary/attemptQuestionState + useQuestionNavigation; render AttemptResultTracker/AttemptResultQuestion. resultPresentation giữ label/palette chung cho card/tracker; formatPracticePoints chỉ định dạng hiển thị. PracticeQuestion dùng embedded/disabled để hiện response, AnswerView giữ renderer nội dung.

QuestionTrackerGrid generic dùng cho PracticeQuestionTracker và AttemptResultTracker: nhóm số câu, states/legend/activeId/onNavigate. useQuestionNavigation tách nguyên logic viewport/anchor/reduced-motion/cleanup từ usePracticeProgress, được cả practice/result dùng. usePracticeProgress tiếp tục trả progress/sections/navigation như trước. Không đổi route/service/backend. [Inventory/tests](attempt-result-ui-report.md).

## Sections câu hỏi và heading — 2026-11-30

practiceQuestionSections(questions) → PracticeQuestionSection[] ({type,order,questions:[{question,order}]}), usePracticeProgress memoize theo questions và trả sections. PracticePage render section/h2 rồi PracticeQuestion(showType=false), giữ practiceQuestionAnchor theo ID. PracticeQuestion.showType default true chỉ điều khiển nhãn loại hiển thị, không đổi type dùng chọn control hoặc legend hỗ trợ accessibility. [Inventory/tests](practice-section-headings-report.md).

## Loading AI qua component dùng lại — 2026-11-30

Loader(message?,description?) là component hiện có được dùng ở MatrixDetails khi isSubmitting, PracticePage khi usePractice.isSubmitting và ResultPage khi retry.isPending. useMatrixDetails giữ submitting ref qua request/navigation; usePractice trả isSubmitting = mutation pending hoặc isNavigating và giữ guard đến unmount sau success. useAttemptResult thêm retryAnswers có guard, cache response đủ kết quả trước kết thúc pending. Không thêm route/DTO/backend hoặc component loading mới. [Sources/tests](ai-loading-ui-report.md).

## Call graph sinh đáp án qua module AI — 2026-11-30

PracticeSubmissionService.generate → GenerateAnswerRequestDTO → AIAnswerGenerationService.generate → AIImageService/AiUsageService/provider → AIAnswerResponseDTO → PracticeModels.Answer → PracticeRules.validateGeneratedAnswer → IPracticeRepository.finishAnswer. Executor aiAnswerExecutor4 luồng/queue16 nằm ở AIAnswerGenerationConfig; scheduler practiceScheduler ở PracticeSchedulingConfig. Chuyển tests 1–1 theo package ai, giữ scheduler test ở practice; thêm mapping/validation regression. [Inventory](ai-answer-module-refactor-report.md).

## Presentation làm đề và tracking — 2026-11-29

PracticePage → PracticeShell(wide/backHref/backLabel) + PracticeQuestion/PracticeQuestionTracker. PracticeQuestion → PracticeAnswerOption dùng chung cho nhiều lựa chọn và hai radio mỗi mệnh đề đúng/sai. usePractice gọi usePracticeProgress; hook lấy practiceProgress/practiceResponseState để tính tiến độ từ questions/responses và quản lý activeId/goToQuestion theo viewport. Anchor dùng practiceQuestionAnchor; rAF gộp scroll/resize, cleanup listener/frame khi đóng trang. Không có persistence/network mới; submit/cache/idempotency giữ nguyên. [Inventory/validation](practice-ui-implementation-report.md).

## Thao tác trên card duyệt đáp án — 2026-11-29

AnswerReviewCard.processingAction là save/approve, onReview chỉ nhận approve. useAnswerReview giữ save(FormData)/review(approve), bỏ action/notice needs-attention ở UI. Backend, service API needs-attention và badge NEEDS_ATTENTION legacy giữ nguyên. [Files/validation](current-status.md#bỏ-nút-cần-xử-lý-khi-duyệt-đáp-án--2026-11-29).

## Symbols nội dung đáp án — 2026-11-29

PracticeModels.Answer.content → ContentDTO. PracticeSubmissionService → AIAnswerGenerationService; PracticeRules.validateGeneratedAnswer → AnswerContentService.validate; AnswerReviewUsecase.edit → AnswerContentService.prepareEdit → S3Service → repository CAS; PracticeUsecase.displayAnswer/displayResult → AnswerContentService.display. AnswerReviewController thêm editWithImages cùng path PATCH theo consumes multipart, giữ JSON edit.

FE AnswerView → ReferencedContent; AnswerEditor → useAnswerEditor/useQuestionContentEditor + QuestionContentEditor → useAnswerReview/PracticeService.edit → multipart BFF. usePendingQuestionEdit cũng dùng hook chung, giữ payload câu hỏi trước đây. [Inventory đầy đủ](answer-content-implementation-report.md).

## Module submit đồng bộ — 2026-11-29

PracticeController.submit/retry → PracticeUsecase.submit/retry → PracticeSubmissionService.complete → IPracticeRepository.claimSubmission/claimAnswer/finishAnswer/finishAttempt + AIAnswerGenerationService/PracticeRules. PracticeExceptionHandler trả ProcessingError có ID bài đã lưu. AIAnswerGenerationConfig cung cấp aiAnswerExecutor; PracticeJobs.gradeAttempts giữ regrade, bỏ generateAnswers. FE usePractice/useAttemptResult → PracticeService → BFF → adapter giữ response đồng bộ; kết quả cache theo owner/attempt trước điều hướng. [Inventory từng file/symbol](practice-synchronous-submit-report.md).

## Presentation duyệt đáp án — 2026-11-29

ModeratorLayout → AnswerReviewPage → AnswerReviewCard → PracticeQuestion embedded / AnswerView / AnswerEditor. Page không dùng shell/navbar riêng. useAnswerReview giữ query/mutation, notice, refresh và bounds phân trang; card chỉ giữ state mở/đóng editor. PracticeQuestion thêm prop embedded mặc định false, không đổi giao diện trang teacher. AnswerEditor thêm onCancel/saving, dùng style control đồng bộ. [Báo cáo](answer-review-ui-report.md).

## Điều phối sinh đề và writer — 2026-11-29

ExamController → ExamUsecase.generateExam (NOT_SUPPORTED) → QuestionService.generateExamQuestions (NOT_SUPPORTED, chỉ prepare) → ExamGeneratedDTO {questions,errors,pendingQuestions} → ExamPersistenceService.save (@Transactional) → QuestionService.savePendingQuestions (MANDATORY) → IQuestionRepository + QuestionReviewService, và IExamRepository.saveExam → commit → QuestionService.notifyGeneratedQuestions. Khi thiếu câu, QuestionService.findQuestionsWithSameConfig tách câu cùng cấu hình từ `allQuestionsInLessons` bằng `matchesConfig` dùng chung với vòng lặp chọn câu, rồi map qua QuestionDTOMapper.entityToCommonDTO gán vào GenerateQuestionRequestDTO.existingQuestions trước khi gọi AIQuestionGenerationService.generateQuestions (chữ ký và prompt giữ nguyên). [Inventory/validation](exam-generation-transaction-report.md).

## Module làm bài — 2026-11-29

`PracticeController → PracticeUsecase → IPracticeRepository/ExamService/UserService/S3Service`; `PracticeRules` kiểm payload/đáp án/hash và tính điểm. `AnswerReviewController → AnswerReviewUsecase` xử lý revision guards. `PracticeSubmissionService → AIAnswerGenerationService → AIImageService/AiUsageService/DeepSeek`, claim và lưu qua PracticeRepositoryImpl. Frontend thêm practice entry/question/editor/shell, hooks làm bài/lịch sử/kết quả/review và adapter BFF. [Inventory đầy đủ](practice-implementation-report.md).

## Chuẩn hóa test auth — 2026-11-20

Test auth được gộp/đổi tên và chuyển package theo production class; tên method `test_<method>_<NNN>`, DisplayName tiếng Việt và fixtures cố định. Không đổi production symbols/routes/DTO/schema. Xem [inventory đầy đủ và validation](auth-test-rule-alignment-report.md).

## Shared ADMIN presentation — 2026-11-19

AdminPageHeader (title/description/onRefresh/refreshing/disabled) dùng ở pages transactions/users/ai, gom style header và nút Làm mới. AdminPagination (page one-based/totalPages/pageSize/itemLabel/onPageChange/disabled) dùng ở TransactionTable và users page; TransactionTable chuyển data.page+1 khi render và page-1 trong callback để giữ contract zero-based. transactionDisplay.transactionStatusClass cung cấp màu badge. TransactionFilters/TransactionTable vẫn tách render khỏi useAdminTransactions; không thêm API/hook/business logic. [Inventory và validation](current-status.md#đồng-bộ-style-quản-lý-giao-dịch-với-admin--2026-11-19).

## Payment/AI sau khi gỡ refund — 2026-11-19

QuestionService.generateExamQuestions overload có userId dùng UserService.findById kiểm active/effective PLUS trước AI; không phụ thuộc payment refund. PaymentUsecase.process chỉ grantPaidPlus và lưu payment result/outbox. PaymentRepositoryImpl bỏ ordersForUser; claimEmail lọc refundId=null cho tương thích outbox lịch sử. UserService/UserUsecase bỏ paidPlusExpiry/hasLegacyPlus/revokePaidTime; UserRepositoryImpl bỏ revokePaidTime nhưng giữ grantPlus/updateOnly. PaymentStorageMigrationRepositoryImpl bỏ RefundAccounts coverage; giữ migration provider embedded/ObjectId hiện có. VnpayGateway bỏ refund/validRefund/queryRefund. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md).

## Frontend origin cho Google/OTP qua proxy — 2026-11-18

[flow.ts.getFrontendOrigin](../frontend/app/api/auth/flow.ts) chọn origin cấu hình `FRONTEND_URL` hoặc request fallback; `requireSameOrigin` so sánh với cùng origin. [Google callback GET](../frontend/app/api/auth/google/callback/route.ts) dùng cho redirect200/202/error; [Google start GET](../frontend/app/api/auth/google/start/route.ts) dùng cho redirect lỗi thiếu backend. Không thêm route/DTO/model. [Cấu hình](tech-stack.md#frontend-origin-cho-googleotp-qua-proxy--2026-11-18), [validation](current-status.md#frontend-origin-cho-googleotp-qua-proxy--2026-11-18).

## Payment embedded VNPay - 2026-11-18

- PaymentOrderDocument.vnpayTransaction embeds VnpayTransactionDocument (four fields, no id/@Document). PaymentOrderEntity.vnpayTransaction references VnpayTransactionEntity with the same four fields. userId retains ObjectId storage/Java String.
- PaymentMapper.toEntity/toDocument overloads map each pair and nested data automatically. PaymentRepositoryImpl.assemble validates embedded presence; requireProvider rejects missing nested data before insert/update. No separate provider collection access in normal reads/writes.
- AdminTransactionIndexConfig creates PaymentOrders(vnpayTransaction.transactionNo). Search/count use the same nested predicate. claimVerification atomically checks owner and updates vnpayTransaction.lastVerifiedAt; result updates preserve that timestamp.
- PaymentController/PaymentUsecase forward current request IP to VnpayGateway.paymentUrl. PaymentOrderEntity.isManualReview remains derived.
- PaymentStorageMigrationRunner -> PaymentStorageMigrationUsecase.migrate/assertCurrent -> IPaymentStorageMigrationRepository/PaymentStorageMigrationRepositoryImpl. The intermediate VnpayTransactions name appears only as a legacy migration source.

[Complete inventory and checks](payment-storage-refactor-report.md).

## Migration auth bằng Java — 2026-11-14

AuthMigrationRunner (ConditionalOnProperty auth.migration.enabled=true, Order.HIGHEST_PRECEDENCE) → AuthMigrationUsecase.migrate → IAuthMigrationRepository.findUsers/dropLegacyIndexes/apply → AuthMigrationRepositoryImpl/MongoTemplate. AuthMigrationUserEntity giữ legacy scalar fields/opaque ID; AuthMigrationChangeEntity chỉ chứa ID/email/optional loginMethod, không phải HTTP DTO hay collection mới. AuthIndexConfig có order tiếp sau để kiểm email và tạo indexes. AuthMigrationUsecaseTest/AuthMigrationRepositoryImplTest/AuthMigrationRunnerTest thay test Node; hai file backend/scripts/prepare-auth-indexes.* đã xóa. [Inventory/validation](auth-java-migration-implementation-report.md).

## Callback Google dưới /auth — 2026-11-14

SecurityConfig.googleSecurityFilterChain: matcher callback `/auth/login/oauth2/code/google`, oauth2Login.redirectionEndpoint.baseUri `/auth/login/oauth2/code/*`. SecurityConstants.PUBLIC_PATHS và application.yml redirect-uri đồng bộ; xử lý qua Spring filter, không thêm controller. SecurityConfigTest dùng redirect-uri từ YAML; JwtAuthenticationFilterTest kiểm public path mới/khóa path cũ và liền kề. [API](api-reference.md), [validation](google-auth-implementation-report.md#callback-google-dưới-auth--2026-11-14).

## Auth OTP/Google — 2026-11-13

- VerificationController.register/metadata/resend/verify/exchange → VerificationUsecase.register/metadata/resend/verify/googleHandoff/exchange → IVerificationRepository.insert/find/reserveEmail/replaceOtp/markReady/failAttempt/consumeOtp/consumeHandoff. VerificationMapper tách domain/document; VerificationResponseDTO, VerifyOtpRequestDTO, GoogleExchangeRequestDTO là HTTP types; VerificationException mang code/status/retryAfter.
- UserService/UserUsecase.hasGoogleLink/linkGoogle → UserRepositoryImpl; UserDocument.email/googleSubject, UserEntity.googleSubject. AuthUsecase.register bị thay bằng VerificationUsecase.register; AuthUsecase.generateToken vẫn phát JWT/lưu refresh. AuthMigrationRunner/Usecase/Repository + AuthIndexConfig quản lý migration Java và indexes.
- EmailNormalizer.normalize/isCanonical dùng chung cho verification, lookup/save user và startup guard. Bỏ findByGoogleSubject; hasGoogleLink(email,subject) kiểm liên kết sau lookup email; UserRepositoryImpl.linkGoogle(id,subject,loginMethod) ghi sub/phương thức trong cùng partial conditional update.
- SecurityConfig.googleSecurityFilterChain riêng OAuth; CustomOAuth2UserService giờ là OIDC loader; OAuth2AuthenticationSuccessHandler chỉ tạo handoff. AuthController không còn register declaration.
- Frontend AuthService.register trả VerificationEntity; IAuthRepository/AuthRepositoryImpl/RegisterUsecase trả AuthFlowResult phía server. IVerificationRepository/VerificationRepositoryImpl/VerificationUsecase thêm metadata/verify/resend/exchange. useRegister chuyển /auth/verify-email; useVerifyEmail giữ countdown/server offset, mutation guard, error/cache/redirect. GoogleAuthButton dùng chung; proxy public đúng routes mới. [API](api-reference.md), [file inventory/validation](google-auth-implementation-report.md).

## Xuất ma trận đề — 2026-11-12

Exam page → `useExam.handleExportMatrix` → `ExportService.exportMatrix` → Next `/api/exporter/matrix` → `ExportMatrixUsecase` → `IExporterRepository.exportMatrix/ExporterRepositoryImpl` → Java `ExporterController.exportMatrix/ExporterUsecase.exportMatrix` → `ExamService.getExamMatrixById/ExamUsecase.getExamMatrixById` → owner-filtered `IExamRepository.getExamById` → `ExamMatrixDTO`. Java POST `export.url + "matrix"` → Express `exportMatrixAsWord` → `GenerateMatrixWordFileUsecase` → `buildMatrixTable/buildMatrixDetailsTable` → DOCX binary.

`ExportMatrixRequestDTO` và frontend `ExportMatrixPayload` kiểm tra đầu vào; `UnprocessableEntityException`/GlobalExceptionHandler trả 422 khi thiếu snapshot. `isMatrixWordPayload` kiểm tra payload Express. Frontend `downloadBlob` dùng chung cho xuất đề và ma trận; hook quản lý khóa thao tác/lỗi Blob JSON. [Danh sách file/symbol](matrix-export-implementation-report.md), [contract](api-reference.md#xuất-ma-trận-đề--2026-11-12).

Style theo mẫu: `GenerateMatrixWordFileUsecase` → [prepareMatrixExport](../exporter-service/src/routes/exporter/usecase/util/MatrixExportData.ts) chuẩn bị `MatrixExportData/MatrixExportRow`, nhóm snapshot và ánh xạ mức độ → builders render header/body/summary dùng chung. Utility có `sumCounts`, `levelTotals`, `pointsForCount`, `percentageForCount`, `formatMatrixNumber`; N từ matrix dùng chung cho hai bảng, không tính điểm trong Java/FE; từ 2026-12-21 N là tổng lệnh hỏi quy đổi từ số câu lưu trong snapshot. `buildMatrixTable/buildMatrixDetailsTable` nay nhận MatrixExportData thay raw payload; wire DTO không đổi.

## Refund module — 2026-11-09

**Đã gỡ khỏi phạm vi KLTN ngày 2026-11-19.** Không còn route, service, job hoặc model runtime của flow này. Dữ liệu lịch sử không bị xóa trên DB thật. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md) ghi nhận phạm vi hiện hành; [báo cáo cũ](refund-implementation-report.md) chỉ là lịch sử triển khai.

## Snapshot hiện tại — 2026-11-06

Đối chiếu source/config tại commit `abcde6e`. Entry points hiện có:11 Spring controllers,25 App Router pages,49 Next route files/51 HTTP handlers và1 Express route. AdminUsersPage/AiManagementPage, moderator review/editor và Bill/usePayment đều có source; không dùng các mô tả placeholder của snapshot cũ để kết luận hiện trạng.

Các mục có ngày cũ là bằng chứng lịch sử của từng lần triển khai; khi mâu thuẫn, dùng snapshot hiện tại và source được dẫn. Không suy ra production hoặc kiểm thử end-to-end đã đạt từ việc có code.

## Cấu hình giới hạn AI — 2026-11-01

- `AiManagementPage` nối `openBudget/cancelBudget`, trạng thái editing/conflict và budget đã lưu từ `useAiManagement` vào `AiBudgetForm`. Component render summary và chỉ mở form khi chọn Cấu hình giới hạn.
- Hook quản lý draft, validation riêng, mutation guard và conflict đến khi reload thành công. Save cập nhật budget cache, đóng form và invalidate status; lỗi status sau lưu được page phân biệt với lỗi lưu.
- `AiStatusPanel/LimitProgress` hiển thị thêm giới hạn cấu hình bên cạnh usage/remaining. Giữ GET/PUT budget, GET status, DTO/schema và backend enforcement hiện có.

[Inventory](source-catalog.md#cấu-hình-giới-hạn-ai--2026-11-01), [luồng](business-flows.md#cấu-hình-giới-hạn-ai--2026-11-01).

## Khu vực ADMIN hai tính năng — 2026-11-01

`getRoleHome` là mapping dùng chung cho `useLogin` và `Home`: ADMIN → /admin/users, MODERATOR → /moderator/question-files, các role khác → /. AdminPage (/admin) redirect tới /admin/users, AdminLayout vẫn kiểm ROLE_ADMIN.

AdminUsersPage → useAdminUsers → AdminService → GET users/search, PUT role/lock/unlock, DELETE user BFF → usecases admin hiện có → IAdminRepository/AdminRepositoryImpl → AdminController/AdminUsecase. AdminUserEntity tách khỏi UserEntity, khớp isActive của backend. AdminUserRow render dữ liệu/thao tác, AdminUserActionDialog giữ native dialog/focus/Escape; hook quản lý query/search/client pagination/mutation/confirmation/ref chống submit lặp. Navbar phân nhánh ADMIN với đúng hai links, useNavBar ẩn billing theo role.

[Types](../frontend/domain/entities/adminUser.entity.ts), [hook](../frontend/presentation/hooks/Admin/useAdminUsers.ts), [page](<../frontend/app/(site)/admin/users/page.tsx>), [API](api-reference.md#khu-vực-admin-hai-tính-năng--2026-11-01).


## Quản lý usage/budget AI — 2026-11-01

- UI: `AdminLayout` kiểm role → `AiManagementPage` → `useAiManagement` (filters/query/form/revision/ref chống submit lặp) → `AiManagementService` → Next handlers usage/status/budget → `handleAiManagement` → frontend `AiManagementUsecase` → `IAiManagementRepository/AiManagementRepositoryImpl`.
- Backend: `AiManagementController` `/admin/ai` ROLE_ADMIN → `AiManagementUsecase.report/status/getBudget/updateBudget` → `IAiUsageRepository/AiUsageRepositoryImpl` → AiUsage/AiBudget. Mapper `AiUsageMapper` tách document/entity; `AiManagementDTO` chứa BudgetDTO, DailyUsageDTO, UsageReportDTO, BalanceInfoDTO, BalanceDTO, StatusDTO.
- AI chung: `AIQuestionGenerationService.generateQuestions` → `AiUsageService.begin/complete`; `AiManagementUsecase.status` → `DeepSeekBalanceService.getBalance`. `AiPricingProperties` map model → giá cao điểm USD. `AiAccessException` → `GlobalExceptionHandler.handleAiAccess`, hai BFF tạo đề/review giữ code/status.
- Reusable UI: `AiMetricCard`, `AiUsageChart`, `AiStatusPanel` và `AiBudgetForm`; formatting tại utils/aiManagement. Backend repository aggregation theo ngày Việt Nam, không để query hoặc nghiệp vụ trong component/controller.

[API/DTO](api-reference.md#quản-lý-usagebudget-ai--2026-11-01), [inventory từng file](source-catalog.md#quản-lý-usagebudget-ai--2026-11-01), [schema](database-schema.md#quản-lý-usagebudget-ai--2026-11-01).

## Kiểm duyệt câu hỏi AI — 2026-10-31

- Approve/reject: ReviewPage → PendingQuestionCard → usePendingQuestions.handleAction → ModeratorService.reviewPendingQuestion → Next POST /api/moderator/questions/[id]/[action] → frontend ReviewPendingQuestionUsecase.execute → IModeratorRepository/ModeratorRepositoryImpl.reviewPendingQuestion → ModeratorController.approvePendingQuestion/rejectPendingQuestion → backend ReviewPendingQuestionUsecase.approve/reject.
- Điều phối: QuestionService.getPendingForEdit/commitPendingReview → IQuestionRepository.updatePendingState → MongoTemplate; QuestionReviewService.state/saveCandidate/delete → QuestionReviewUsecase.states/saveCandidate/delete → IQuestionReviewRepository.findByIds/ensureExists/update/delete → QuestionsReview. Review coordinator dùng ChapterService.getAll/AIQuestionGenerationService.generateQuestions và TransactionTemplate.
- Read: QuestionService.findPending lấy Questions rồi batch review states, attachReview thêm count/revision/latestRegeneratedQuestion; ModeratorUsecase ký ảnh của cả bản gốc và snapshot.
- Edit: usePendingQuestionEdit gửi reviewRevision; EditPendingQuestionUsecase dùng snapshot cuối làm baseline, gọi QuestionService.updatePendingContent overload 5 tham số có transaction. Có candidate thì chỉ touch version gốc và lưu snapshot; không có thì giữ update content cũ.
- DTO mới: ReviewPendingQuestionDTO, RejectPendingQuestionResponseDTO, common QuestionReviewStateDTO; PendingQuestionDTO thêm count/revision/latest; QuestionReviewMapper thêm toDTO/toSnapshot. Models review thêm regenerationCount/revision. Không đổi exam/exporter.
- AIQuestionGenerationService.buildPrompt → private getStringBuilder dựng đặc tả các GenerateQuestionRequestDTO; phần gọi AI và định dạng kết quả giữ nguyên. Commit backend/test/frontend đã merge vào main tại d3ad7a3; validation mới nhất ở current-status, gồm một test failure còn tồn tại.

[Inventory và mô tả từng file](source-catalog.md#kiểm-duyệt-câu-hỏi-ai--2026-10-31), [API](api-reference.md#kiểm-duyệt-câu-hỏi-ai--2026-10-31).


## Chỉnh sửa câu hỏi — 2026-10-29

ReviewPage → PendingQuestionCard → PendingQuestionEditForm → QuestionContentEditor/usePendingQuestionEdit → ModeratorService.editPendingQuestion → Next PATCH `/api/moderator/questions/[id]` → frontend EditPendingQuestionUsecase → IModeratorRepository/ModeratorRepositoryImpl.editPendingQuestion → ModeratorController.editPendingQuestion → backend EditPendingQuestionUsecase.execute → QuestionService.getPendingForEdit/updatePendingContent → IQuestionRepository.findById/updatePendingContent → QuestionRepositoryImpl. DTO request EditPendingQuestionDTO; common PendingQuestionDTO bổ sung updatedAt; QuestionDTOMapper.contentDTOToEntity map vào domain trước adapter.

Edit usecase phối hợp S3Service.uploadImageFile/deleteFile. QuestionImageReference.isStoredKey dùng chung với ModeratorUsecase.signContent để phân biệt mô tả và key. ReferencedContent render math/image/description dùng lại từ QuestionContent, MultipleChoiceContent và preview editor; utils questionContentEditor tách parser/serialization/validation khỏi component. ConflictException → GlobalExceptionHandler trả 409. Các endpoint cũ và phân trang 10 câu giữ nguyên. [API](api-reference.md), [inventory](source-catalog.md).

## Giao diện review — 2026-10-27

`ReviewPage` → `usePendingQuestions` → `ModeratorService.getPendingQuestions` → Next GET `/api/moderator/questions/pending` → `GetPendingQuestionsUsecase` → `IModeratorRepository/ModeratorRepositoryImpl` → `ModeratorController.listPendingQuestions` → `ModeratorUsecase.listPendingQuestions` → `QuestionService.findPending` → `IQuestionRepository.findPending/countPending` → `QuestionRepositoryImpl` → Questions. Repository trả `List<QuestionEntity>` và long riêng, hai query dùng chung `pendingQuery`; QuestionService gọi mapper chuyển `PendingQuestionDTO`, tạo `PendingQuestionPageDTO` và tính totalPages. Không QuestionPageEntity hoặc DTO trong kết quả infrastructure. ModeratorUsecase dùng `ChapterService.getAll` map tên/tìm chương-bài và S3Service ký ảnh trên DTO. Hook quản lý filters/debounce/page/query/cache theo user và thông báo; card giữ form sửa thử. Approve/reject đã nối POST [action], edit nối PATCH multipart; xem section kiểm duyệt câu hỏi AI phía trên.

[Page](../frontend/app/(site)/moderator/review/page.tsx), [card](../frontend/presentation/components/Moderator/PendingQuestionCard.tsx), [hook](../frontend/presentation/hooks/Moderator/usePendingQuestions.ts), [Next route](../frontend/app/api/moderator/questions/pending/route.ts), [API](api-reference.md).

## Collection câu hỏi cần duyệt — 2026-10-26

QuestionService.generateExamQuestions → QuestionReviewService.createForQuestions → QuestionReviewUsecase.createForQuestions → QuestionReviewEntity → IQuestionReviewRepository.saveReviews → QuestionReviewRepositoryImpl → QuestionReviewMapper → QuestionReviewDocument → QuestionsReview. regeneratedQuestions dùng RegeneratedQuestionEntity/RegeneratedQuestionDocument; ContentRegeneratedEntity/VariablesRegeneratedEntity và ContentDocument/VariablesDocument nằm trong questionReview. Mapper không uses QuestionMapper, không có import từ package question trong module review.

Bằng chứng: [QuestionReviewDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/QuestionReviewDocument.java), [RegeneratedQuestionEntity](../backend/src/main/java/com/wedu/exam_creation/questionReview/domain/entity/RegeneratedQuestionEntity.java), [RegeneratedQuestionDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/RegeneratedQuestionDocument.java), [QuestionReviewMapper](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/mapper/QuestionReviewMapper.java).

## Trạng thái câu hỏi — 2026-10-26

QuestionService.insertFromDocx(List<NewQuestionDTO>) → private insert(List<NewQuestionDTO>, String status) → IQuestionRepository.saveQuestions → QuestionMapper.toDocument → Questions.status. Parse dùng APPROVED, generateExamQuestions truyền PENDING_REVIEW cho AI. toEntity giữ status; legacy null. Không enum/route/HTTP DTO mới.

Bằng chứng: [QuestionService](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java), [QuestionDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/QuestionDocument.java).

## Kiểm duyệt S3 — bổ sung 2026-10-25

- QuestionFilesPage → QuestionFilePreviewDialog/QuestionFileReviewForm → useQuestionFileReview → ModeratorService → Next approve/reject → ApproveQuestionFileUsecase/RejectQuestionFileUsecase → IModeratorRepository/ModeratorRepositoryImpl → ModeratorController → [ModeratorUsecase](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java).
- Approve: S3Service.readDocumentFile → StoredDocumentFile hoặc multipart chỉnh sửa → S3Service.validateDocumentFile → ModeratorUsecase.parseDocument → importer frozen → deleteFile. DTO {questionIds,fileDeleted,message}; fileDeleted=false chỉ retry xóa trong phiên UI.
- Reject: RejectQuestionFileDTO {key,reason} → validate email/lý do → kiểm tra tồn tại → deleteFile → MailService.sendQuestionFileRejectionEmail. Email lỗi chỉ log, không Telegram, vẫn 204.
- useQuestionFilePreview dùng chung renderer/sandbox cho key S3 hoặc File cục bộ; useQuestionFiles quản lý refresh/cache và cleanupKeys trong bộ nhớ. Không đổi schema hoặc thêm receipt/audit.

[API](api-reference.md#duyệttừ-chối-tệp--2026-10-25), [kiểm tra](current-status.md#kiểm-duyệt-tệp-s3--2026-10-25). Các dòng snapshot bên dưới mô tả trước khi bổ sung workflow này.


Inventory đối chiếu working tree 2026-11-06. Danh mục declaration/API lấy từ source, không từ endpoint server đang chạy. Endpoint tồn tại không chứng minh end-to-end pass; [current-status.md](current-status.md) ghi trạng thái và hạn chế. Links source dùng đường dẫn tương đối từ codex/.

## 1. Entry points và ranh giới

`QuestionFilesPage` render từng tệp qua [QuestionFileRow](../frontend/presentation/components/Moderator/QuestionFileRow.tsx). Component nhận dữ liệu đã định dạng, `isDeleting` và `onDelete`; chỉ hiển thị dòng bảng và chuyển sự kiện xóa về hook, không gọi API.

Xóa question file: `QuestionFilesPage → useQuestionFiles → ModeratorService.deleteQuestionFile → Next DELETE → DeleteQuestionFileUsecase → IModeratorRepository.deleteQuestionFile → ModeratorRepositoryImpl → ModeratorController.deleteQuestionFile → ModeratorUsecase.deleteQuestionFile → S3Service.deleteFile → S3Client.deleteObject`. [useQuestionFiles](../frontend/presentation/hooks/Moderator/useQuestionFiles.ts) quản lý query/mutation, state/ref hộp thoại, cache, thông báo và handler; trả files có sizeLabel/lastModifiedLabel để page chỉ render. Chỉ moderator, chỉ prefix `question-files/`; không đổi database hoặc API. [Contract](api-reference.md), [hộp thoại](../frontend/presentation/components/Moderator/DeleteQuestionFileDialog.tsx), [usecase frontend](../frontend/usecases/moderator/DeleteQuestionFileUsecase.ts).

| Module | Entry point | Cấu trúc/contract |
| --- | --- | --- |
| Frontend | [app/layout.tsx](../frontend/app/layout.tsx), [app/page.tsx](../frontend/app/page.tsx), [proxy.ts](../frontend/proxy.ts) | Pages/components → presentation hooks → presentation services → Next route handlers → usecases → domain repository → Axios adapters. Kiểm tra call site vì còn service/helper cũ. |
| Backend | [BackendApplication](../backend/src/main/java/com/wedu/exam_creation/BackendApplication.java) | Feature controllers/usecases, domain entities/repositories, DTOs, Mongo documents/adapters; facade services/common DTOs liên feature. |
| Exporter | [src/app.ts](../exporter-service/src/app.ts), [exporter.route.ts](../exporter-service/src/routes/exporter/exporter.route.ts) | Express JSON → controller → GenerateWordFileUsecase → builders → LaTeX converter; trả DOCX bytes. |

## 2. Quan hệ feature backend

| Feature | Symbols chính và dependency |
| --- | --- |
| auth | `AuthController → AuthUsecase → UserService, SecurityService, RefreshTokenService, PasswordResetTokenService, AuthDTOMapper` |
| security | `SecurityConfig → JwtAuthenticationFilter, CustomOAuth2UserService, OAuth2AuthenticationSuccessHandler`; JWT provider + user details/principal; SecurityService facade BCrypt/JWT |
| user | `UserController → UserUsecase → UserRepositoryImpl, UserDTOMapper, UserCommonDTOMapper, RefreshTokenService, S3Service, TelegramNotificationService`; UserService facade |
| admin | `AdminController → AdminUsecase → UserService, UserCommonDTOMapper` |
| chapter | `ChapterController → ChapterUsecase → IChapterRepository, ChapterDTOMapper`; ChapterService insert/getByIds cho importer/draft/exam |
| draft | `DraftController → DraftUsecase → IDraftRepository, ChapterService, DraftDTOMapper, DraftUtil`; DraftService get/delete cho feature khác |
| question | `QuestionService → IQuestionRepository, QuestionDTOMapper, AIQuestionGenerationService, TelegramNotificationService`; không có QuestionController CRUD riêng |
| exam | `ExamController → ExamUsecase/ExamService → IExamRepository, QuestionService, DraftService, ChapterService, response mappers, S3Service` |
| importer/moderator | `ModeratorController → ModeratorUsecase → ImporterService` cho parse; `ModeratorUsecase → S3Service.listQuestionFiles` cho list/download metadata. UI moderator và Next GET dùng GetQuestionFilesUsecase; parse và review chưa được nối bằng submission record. |
| exporter | `ExporterController → ExporterUsecase → ExamService, RestTemplate → Express`; tải ảnh bằng CompletableFuture |
| refreshToken | `RefreshTokenService → IRefreshTokenRepository/RefreshTokenRepositoryImpl, RefreshTokenDTOMapper` |
| passwordResetToken/mail | `PasswordResetTokenService → PasswordResetTokenUsecase → UserService, IPasswordResetTokenRepository, SecurityService, MailService → JavaMailSender` |
| storage/notification | `StorageController → S3Service → S3Client/S3Presigner/Tika`; TelegramNotificationService → RestTemplate |

Danh mục source từng feature trong source-catalog.md là bằng chứng cho symbols/dependencies; đối chiếu constructor nếu đổi wiring. Không giả định mọi class `Service` chỉ là facade: QuestionService chứa nghiệp vụ lớn; UserUsecase inject implementation cụ thể.

## 3. Contract liên tầng cần giữ

| Contract | Source cần đọc cùng nhau |
| --- | --- |
| Auth input/user/cookies | frontend `presentation/schemas/auth.schema.ts`, `domain/entities/auth.entity.ts`, `AuthRepositoryImpl`; backend `AuthController`, `AuthUsecase`, `auth/dto`, `common/dto/user`; không trả token plaintext ra UI theo type AuthorizedResponseEntity |
| Draft create/update | frontend `domain/entities/draft.entity.ts`, schema, DraftRepositoryImpl; backend `CreateDraftDTO`, `UpdateDraftDTO/UpdateParamDTO`, domain payloads, DraftDTO/common draft DTO |
| Generate exam | `ExamController.generateExam` → `ExamGeneratedResponseDTO {examId,errors}` ↔ frontend `ExamGeneratedResponseEntity`; backend HTTP 200 trong controller, Next route trả 201 |
| Exam content | backend common `ExamDetailDTO/ExamQuestionDTO/QuestionDetailResponseDTO`, frontend `exam.entity.ts`, response mapper, UI transform helpers |
| Question placeholders | common `ContentDTO/VariablesDTO`, question entity/document, importer DTO/helpers, frontend QuestionContent, exporter ContentDTO/builders; `<math_N>` và `<img_N>` |
| Parse | Java ModeratorController trả List<String>; frontend IModeratorRepository, ModeratorRepositoryImpl, ParseUsecase, ModeratorService trả Promise<string[]> ID câu hỏi. Next route chuyển nguyên JSON array. |
| User profile | Java `CommonUserResponseDTO.isActive` vs frontend `UserEntity.isActived`; đối chiếu JSON runtime trước sửa |
| Chapter list | Java LessonDataResponseDTO trả bankStats; frontend LessonData khai báo flat exerciseTypes/difficultyLevels/learningOutcomes/questionTypes; ChapterRepositoryImpl chưa transform |
| Export Java → Express | Hai `WordPayloadRequestDTO`: examName, questionsSorted[{questionType,questionsData[{id,question,options}]}], imageCache{questions,options}; base64 maps keyed theo image URL |

### Contract bổ sung 24/10

| Contract | Source/behavior cần đọc cùng nhau |
| --- | --- |
| Question files | S3ObjectInfo ↔ QuestionFileEntity; GET /moderator/question-files ↔ Next /api/moderator/question-files; response key/fileName/size/lastModified/presignedUrl. ModeratorLayout chặn UI theo role, backend @PreAuthorize chặn API. |
| DOCX upload | POST /storage/question-file ↔ Next /api/storage/question-file; multipart file/subject, response string key thực tế; StorageService.uploadFileToQuestionBank hiện khai báo string. Backend dùng updateDocumentFile → uploadUniqueDocumentFile, 50 MiB; tên trùng thêm `(n)` bằng S3 conditional PUT; UI text 50 MB. |
| Avatar | Upload image tách storage (5 MiB); user adapter hiện gọi sai /user/avatar/${s3Key} so với backend /user/update-avatar. Hook new QueryClient và key user-profile còn lệch useAuth user. |

## 4. API backend và Next.js

Danh sách method/path/symbol hiện tại được gom tại [API reference](api-reference.md):54 Spring endpoints và 51 Next handlers trong 49 route files. Payment BFF gồm plan,orders,orders/[id],verify,return (5 route files); handler.ts là helper, IPN là rewrite và không tính như Next handler.

Frontend App Router pages:

- [(site)/admin/ai/page.tsx](<../frontend/app/(site)/admin/ai/page.tsx>)
- [(site)/admin/page.tsx](<../frontend/app/(site)/admin/page.tsx>)
- [(site)/admin/users/page.tsx](<../frontend/app/(site)/admin/users/page.tsx>)
- [(site)/auth/forgot-password/page.tsx](<../frontend/app/(site)/auth/forgot-password/page.tsx>)
- [(site)/auth/login/page.tsx](<../frontend/app/(site)/auth/login/page.tsx>)
- [(site)/auth/register/page.tsx](<../frontend/app/(site)/auth/register/page.tsx>)
- [(site)/auth/reset-password/page.tsx](<../frontend/app/(site)/auth/reset-password/page.tsx>)
- [(site)/exam/all/page.tsx](<../frontend/app/(site)/exam/all/page.tsx>)
- [(site)/exam/[examId]/page.tsx](<../frontend/app/(site)/exam/[examId]/page.tsx>)
- [(site)/generate/new/page.tsx](<../frontend/app/(site)/generate/new/page.tsx>)
- [(site)/generate/page.tsx](<../frontend/app/(site)/generate/page.tsx>)
- [(site)/generate/[draftId]/chapter/page.tsx](<../frontend/app/(site)/generate/[draftId]/chapter/page.tsx>)
- [(site)/generate/[draftId]/details/page.tsx](<../frontend/app/(site)/generate/[draftId]/details/page.tsx>)
- [(site)/generate/[draftId]/matrix/page.tsx](<../frontend/app/(site)/generate/[draftId]/matrix/page.tsx>)
- [(site)/generate/[draftId]/page.tsx](<../frontend/app/(site)/generate/[draftId]/page.tsx>)
- [(site)/generate/[draftId]/[chapterId]/page.tsx](<../frontend/app/(site)/generate/[draftId]/[chapterId]/page.tsx>)
- [(site)/landing-page/page.tsx](<../frontend/app/(site)/landing-page/page.tsx>)
- [(site)/me/bill/page.tsx](<../frontend/app/(site)/me/bill/page.tsx>)
- [(site)/me/page.tsx](<../frontend/app/(site)/me/page.tsx>)
- [(site)/moderator/page.tsx](<../frontend/app/(site)/moderator/page.tsx>)
- [(site)/moderator/question-bank/page.tsx](<../frontend/app/(site)/moderator/question-bank/page.tsx>)
- [(site)/moderator/question-files/page.tsx](<../frontend/app/(site)/moderator/question-files/page.tsx>)
- [(site)/moderator/review/page.tsx](<../frontend/app/(site)/moderator/review/page.tsx>)
- [(site)/upload/page.tsx](<../frontend/app/(site)/upload/page.tsx>)
- [page.tsx](<../frontend/app/page.tsx>)

## Luồng xem trước DOCX — 2026-10-25

QuestionFileRow.onPreview → useQuestionFiles.previewFile → [QuestionFilePreviewDialog](../frontend/presentation/components/Moderator/QuestionFilePreviewDialog.tsx) → [useQuestionFilePreview](../frontend/presentation/hooks/Moderator/useQuestionFilePreview.ts) → ModeratorService.getQuestionFileContent → [Next GET /api/moderator/question-files/content](../frontend/app/api/moderator/question-files/content/route.ts) → GetQuestionFileContentUsecase → IModeratorRepository/ModeratorRepositoryImpl → GET /moderator/question-files/content → ModeratorController/ModeratorUsecase.getQuestionFileContent → S3Service.readDocumentFile. Contract binary DOCX, key query, ROLE_MODERATOR; [API](api-reference.md). Không đổi model/database hoặc parse flow.

## Backend question-file content — 2026-10-25

GET /moderator/question-files/content?key=... → [ModeratorController.getQuestionFileContent](../backend/src/main/java/com/wedu/exam_creation/moderator/controller/ModeratorController.java) → [ModeratorUsecase.getQuestionFileContent](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java) → [S3Service.readDocumentFile](../backend/src/main/java/com/wedu/exam_creation/storage/service/S3Service.java) → S3Client.getObjectAsBytes. ROLE_MODERATOR, binary DOCX no-store; không đổi DTO/schema. [Contract](api-reference.md).

## Backend payment module — 2026-11-05

- PaymentController: plan/create/get/verify/confirmReturn/ipn, routes at [API reference](api-reference.md#backend-vnpay-contract--2026-11-05).
- PaymentUsecase: idempotencyKeyHash/findAttempt/newOrderId, owned orders, Return validation, shared transaction/process, expiry and outbox.
- VnpayGateway/VnpayProperties/VnpayQueryException: checkout/signatures/querydr/configuration/safe diagnostic stages.
- PaymentOrderEntity/Document, PaymentEmailEntity/Document, PaymentMapper, IPaymentRepository/PaymentRepositoryImpl: persistence and conditional writes.
- PaymentSchedulingConfig/PaymentJobs: indexes, expiry, leased email delivery.
- PlusEntitlement, UserService/UserUsecase.grantPaidPlus and UserRepositoryImpl.grantPlus/updateRole/updatePassword: effective entitlement and field-specific writes. Common user DTOs add plusExpiresAt.
- ServiceUnavailableException/GlobalExceptionHandler.handleServiceUnavailable:503 mapping; MailService.sendPaymentResultEmail:result delivery.

[Payment source](../backend/src/main/java/com/wedu/exam_creation/payment/usecase/PaymentUsecase.java).

## Frontend payment module — 2026-11-06

- app/(site)/me/bill/page.tsx: plan, account, missing order, result and retry rendering. BillingLayout:shared Navbar.
- usePayment: restore key/reference, openPaymentTab, beginPayment/startPayment/startNewPayment/continuePayment/verifyPayment, pendingReturn/reconcileOrder, updateOrder, polling/focus/overlap cleanup.
- PaymentResult:status, verify and resume interactions.
- PaymentService, PaymentUsecase, IPaymentRepository, PaymentRepositoryImpl: layer-specific plan/create/order/verify/confirmReturn calls.
- app/api/payment/handler.ts and plan/orders/{id}/verify/return routes: authenticated BFF validation and safe503 handling.
- PaymentPlan/PaymentOrder/PaymentReturnParameters:HTTP types; UserEntity.plusExpiresAt:nullable expiry.
- useAuth:effective expiry/cache refresh; useNavBar:teacher upgrade navigation; next.config/proxy:exact public IPN forward.

Matching backend payment endpoints are already available in main through PR #131; this frontend commit adds the UI and BFF on that updated base. [Routes](api-reference.md#frontend-payment-contracts--2026-11-06), [hook](../frontend/presentation/hooks/Payment/usePayment.ts).

## ADMIN transaction lookup — 2026-11-08

/admin/transactions hiển thị trực tiếp TransactionSearchPage → TransactionFilters/TransactionTable → useAdminTransactions → AdminTransactionService.search → GET BFF /api/admin/transactions → AdminTransactionUsecase.search → IAdminTransactionRepository.search/adapter → AdminTransactionController.search → AdminTransactionUsecase.search → IPaymentRepository.searchTransactions/countTransactions. URL cũ /admin/transactions/search chỉ redirect về /admin/transactions (cập nhật 2026-11-19). ADMIN-only, private/no-store; không gọi gateway/provider. Xóa lookup route/method, TransactionDetail và TransactionLookup/Provider DTO. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md).
