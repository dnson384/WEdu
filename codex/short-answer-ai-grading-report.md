# AI chấm câu trả lời ngắn — 2026-12-01

Được user confirm trước triển khai. Trước: PracticeRules.shortCorrect so chuỗi chuẩn hóa hoặc số/sai số/đơn vị. Sau: mọi câu ngắn có nội dung đều được AI đánh giá theo chuẩn tham chiếu, kể cả trùng văn bản. Chấp nhận diễn đạt/công thức/đơn vị tương đương, không yêu cầu giống nguyên văn. Có đáp án APPROVED dùng chuẩn chính thức, chưa duyệt dùng dự kiến; thiếu chuẩn vẫn tạo đáp án chờ duyệt trước. Bỏ trống0 không gọi AI. AI chỉ trả accepted/reason/model; backend giữ đủ điểm hoặc0, không thêm điểm phần lẻ cho short; phân bổ3/4/3 giữ nguyên.

Lưu đánh giá thành công từng câu trong ExamAttempts.shortAnswerEvaluations, fingerprint theo snapshot/response/answer revision/nội dung/approved và graderVersion theo prompt/model. Cache dùng lại khi retry/worker cùng đầu vào; sửa/duyệt đáp án thì đánh giá lại. CAS yêu cầu claimToken và lease còn hiệu lực; worker lease360s, timeout45s/câu/tổng300s, lỗi retry có backoff60s. AI lỗi/không đủ dữ kiện không trở thành0; bài giữ ID và có thể thử lại. Worker regrade lỗi giữ result cũ. Đánh giá không chứa presigned URL, không gọi AI trong transaction.

HTTP/DTO FE, quyền/PLUS/owner, submit idempotency và UI không đổi. Lưu field embedded mới nhưng không thêm collection/index/migration/dependency. OFFICIAL chỉ biểu thị đáp án tham chiếu đã duyệt; chưa có kiểm duyệt riêng từng đánh giá AI. Không tự backfill/chấm lại bài OFFICIAL lịch sử. Chưa xác nhận chất lượng AI hoặc kết nối AI/S3/Atlas thật.

## Toàn bộ files thuộc scope (31)

| File | Thay đổi |
| --- | --- |
| [AIAnswerGenerationService.java](<../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationService.java>) | Tách request JSON/provider/ảnh/usage dùng chung; giữ generate và prompt tạo đáp án. |
| [AIShortAnswerGradingService.java](<../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIShortAnswerGradingService.java>) | Mới: prompt chấm tương đương ý nghĩa, chuẩn chính thức/dự kiến, strict response và grader version. |
| [GradeShortAnswerRequestDTO.java](<../backend/src/main/java/com/wedu/exam_creation/common/dto/ai/request/GradeShortAnswerRequestDTO.java>) | Mới: contract question/reference/official/response. |
| [AIShortAnswerGradeDTO.java](<../backend/src/main/java/com/wedu/exam_creation/common/dto/ai/response/AIShortAnswerGradeDTO.java>) | Mới: accepted/reason/model. |
| [PracticeModels.java](<../backend/src/main/java/com/wedu/exam_creation/practice/domain/PracticeModels.java>) | Thêm record ShortAnswerEvaluation. |
| [ExamAttemptEntity.java](<../backend/src/main/java/com/wedu/exam_creation/practice/domain/ExamAttemptEntity.java>) | Thêm danh sách evaluation tương thích bài cũ. |
| [IPracticeRepository.java](<../backend/src/main/java/com/wedu/exam_creation/practice/domain/IPracticeRepository.java>) | Thêm contract lưu evaluation có token/lease. |
| [ExamAttemptDocument.java](<../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/document/ExamAttemptDocument.java>) | Persist danh sách evaluation embedded. |
| [PracticeRepositoryImpl.java](<../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImpl.java>) | CAS lưu từng câu, worker lease360s và failure backoff60s. |
| [PracticeRules.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeRules.java>) | Bỏ string/numeric matching cho short; fingerprint và tính điểm từ AI evaluation, thiếu thì chưa hoàn tất. |
| [PracticeSubmissionService.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionService.java>) | Dùng grading service với thời gian còn lại của request. |
| [PracticeJobs.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeJobs.java>) | Dùng grading service khi regrade, giữ result cũ khi AI lỗi. |
| [PracticeGradingService.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeGradingService.java>) | Mới: điều phối AI, cache revision, timeout và persist theo claim ngoài transaction. |
| [PracticeFixtures.java](<../backend/src/test/java/com/wedu/exam_creation/practice/PracticeFixtures.java>) | Fixture đánh giá AI giả lập cho tests đang có. |
| [PracticeRulesTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeRulesTest.java>) | Cập nhật contract AI và regression thiếu/stale đánh giá. |
| [PracticeJobsTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeJobsTest.java>) | Stub grader và regression giữ điểm cũ khi regrade lỗi. |
| [PracticeSubmissionServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionServiceTest.java>) | Stub grader, failure lưu bài, fixture request chờ và @Timeout(10). |
| [PracticeGradingServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeGradingServiceTest.java>) | Mới:12 tests grading/cache/revision/blank/timeout/CAS/provider failure. |
| [PracticeRepositoryImplTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImplTest.java>) | CAS token/lease, worker lease và giữ converter coverage với evaluation. |
| [AIShortAnswerGradingServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AIShortAnswerGradingServiceTest.java>) | Mới:5 tests semantic contract/strict JSON/ảnh/usage/provider failure. |
| [PracticeUsecaseTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeUsecaseTest.java>) | Cập nhật fixture result/history theo đánh giá AI giả lập; explicit imports. |
| [development-decisions.md](<../codex/development-decisions.md>) | AI chấm mọi câu trả lời ngắn có nội dung — 2026-12-01 |
| [current-status.md](<../codex/current-status.md>) | Chấm trả lời ngắn bằng AI — 2026-12-01 |
| [module-map.md](<../codex/module-map.md>) | Call chain chấm trả lời ngắn — 2026-12-01 |
| [source-catalog.md](<../codex/source-catalog.md>) | Inventory chấm trả lời ngắn AI — 2026-12-01 |
| [api-reference.md](<../codex/api-reference.md>) | Contract nội bộ AI chấm trả lời ngắn — 2026-12-01 |
| [database-schema.md](<../codex/database-schema.md>) | ExamAttempts.shortAnswerEvaluations — 2026-12-01 |
| [architecture.md](<../codex/architecture.md>) | Ranh giới AI chấm và practice — 2026-12-01 |
| [business-flows.md](<../codex/business-flows.md>) | Submit và regrade trả lời ngắn theo AI — 2026-12-01 |
| [tech-stack.md](<../codex/tech-stack.md>) | Validation và thời gian chấm trả lời ngắn — 2026-12-01 |
| [short-answer-ai-grading-report.md](<../codex/short-answer-ai-grading-report.md>) | Báo cáo này: behavior, inventory và validation. |

## Validation

- Scoped Spotless apply theo tên file (`mvn -q spotless:apply "-DspotlessFiles=.*<ClassName>.*"`); chỉ files scope. Không đổi formatter.
- Targeted: `mvn -q "-Dtest=AIAnswerGenerationServiceTest,AIShortAnswerGradingServiceTest,PracticeRulesTest,PracticeGradingServiceTest,PracticeSubmissionServiceTest,PracticeJobsTest,PracticeRepositoryImplTest" "-DforkedProcessTimeoutInSeconds=90" test`:86 tests,0 failure/error/skipped.
- Regression vòng chờ: `mvn -q "-Dtest=PracticeSubmissionServiceTest#test_complete_006+test_complete_007" "-Dsurefire.timeout=30" "-DforkedProcessTimeoutInSeconds=45" test`:2/2 đạt, khoảng1.5s.
- Regression đọc lịch sử: `mvn -q "-Dtest=PracticeUsecaseTest" "-DforkedProcessTimeoutInSeconds=45" test`:16/16 đạt sau cập nhật fixture.
- Full backend suite: `mvn -q "-DforkedProcessTimeoutInSeconds=120" test` đạt:1593 tests,1586 pass,0 failure/error,7 Mongo payment integration skipped (chưa cấu hình URI). Lần cuối tiến trình test hoàn tất khoảng32s.

Lần đầu chuẩn hóa import gây lỗi biên dịch và hỏng một số chuỗi trong scope, đã sửa/kiểm tra lại. Lọc Spotless ban đầu dùng nhầm glob/comma trong khi property là regex; chạy lại theo tên file. Mockito stub ghi đè gọi answer cũ với null, sửa bằng doThrow. Fixture test_complete_007 dùng rule cũ trả null liên tục trong vòng chờ có đồng hồ giả không tăng, gây CPU cao và tiến trình test bị gián đoạn khi các phiên reset. Đã đổi fixture sang đánh giá AI giả lập, thêm @Timeout(10), chạy riêng2 regression tests đạt rồi targeted86 đạt; không disable/xóa test hoặc nới rule production để pass.

Không chạy frontend validation vì không sửa frontend; không gọi provider/S3/Mongo thật. Chưa có kiểm tra end-to-end/độ chính xác AI. Các thay đổi trước task được giữ nguyên, không stage/commit/push.

Lượt suite đầu:1593 tests,0 failures,1 error ở test_detail_016 do fixture chưa có đánh giá AI,7 Mongo integration skipped. Đã cập nhật fixture tương ứng; lần compile đầu của test bổ sung thiếu import anyBoolean, đã sửa. Không đổi production để làm test cũ pass.

Kiểm tra cuối: git diff --check đạt;21 file Java trong inventory không có wildcard import, var hoặc FQCN com.wedu trong code. Kiểm links31 file đầy đủ. Không còn tiến trình java/javaw sau validation (kiểm tra riêng khi bàn giao).
