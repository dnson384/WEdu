# Sửa transaction khi sinh đề AI — 2026-11-29

## Chẩn đoán và phạm vi

Trace user cung cấp là luồng ExamController → ExamUsecase.generateExam → QuestionService.generateExamQuestions → QuestionRepositoryImpl.saveQuestions/insertAll. MongoDB trả 251 NoSuchTransaction + TransientTransactionError: transaction đã bị abort. Source trước sửa có @Transactional ở coordinator và prepare, nên đọc Mongo trước rồi giữ transaction trong lúc chờ DeepSeek. Đây là rủi ro timeout rõ trong source; chưa có latency/log trước lỗi hoặc cấu hình lifetime Atlas để khẳng định timeout là nguyên nhân duy nhất. Tài liệu MongoDB nêu transaction mặc định phải dưới một phút: [Production considerations](https://www.mongodb.com/docs/manual/core/transactions-production-consideration/).

User đã confirm tách AI ra ngoài transaction, chỉ giữ transaction cho ghi câu AI/review/đề, gửi Telegram sau commit. Không đổi lifetime server, retry policy, cơ chế thiếu câu/count/order/grouping hoặc index Questions. Không sửa upload nhiều file/làm bài trong task này.

## Hành vi trước và sau

Trước: transaction bao trùm đọc draft/bank, gọi AI, lưu câu/review, gửi Telegram và lưu đề. Sau: coordinator và prepare dùng NOT_SUPPORTED; gọi từ transaction khác cũng suspend caller trong lúc chuẩn bị. Câu AI được gán String ObjectId hợp lệ trước, trả về trong DTO nội bộ pendingQuestions cùng groups tham chiếu đúng ID; chưa ghi DB.

Writer bean riêng ExamPersistenceService.save có @Transactional. Trong đó QuestionService.savePendingQuestions (MANDATORY) lưu câu PENDING_REVIEW, kiểm ID trả về khớp ID chuẩn bị, tạo QuestionsReview rồi writer lưu Exam. Lỗi bất kỳ bước ghi nào rollback cùng transaction. Không dùng self-invocation để mở transaction. Chỉ sau khi writer proxy trả về và commit xong mới notifyGeneratedQuestions; lỗi Telegram chỉ log loại exception và không làm lỗi request đã lưu đề. Không tự retry AI, usage/budget hiện có vẫn được lưu độc lập kể cả transaction ghi đề thất bại.

HTTP vẫn trả {examId,errors}; không đổi route/schema/DB index/dependency. ExamGeneratedDTO là contract nội bộ, thêm pendingQuestions và giữ constructor hai tham số. ID câu vẫn là ObjectId, không đổi mapper hoặc kiểu lưu.

## Files trong task

| File | Thay đổi |
| --- | --- |
| [ExamUsecase.java](../backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamUsecase.java) | Suspend transaction khi chuẩn bị, gọi writer rồi mới thông báo. |
| [ExamPersistenceService.java](../backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamPersistenceService.java) | Bean mới chứa transaction ghi câu/review/đề. |
| [QuestionService.java](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java) | Prepare không ghi DB, ID chuẩn bị, method lưu bắt buộc transaction và notify best-effort. |
| [ExamGeneratedDTO.java](../backend/src/main/java/com/wedu/exam_creation/common/dto/exam/response/ExamGeneratedDTO.java) | Bổ sung danh sách câu AI chờ lưu trong DTO nội bộ. |
| [ExamUsecaseTest.java](../backend/src/test/java/com/wedu/exam_creation/exam/usecase/ExamUsecaseTest.java) | Cập nhật mock writer, regression AI ngoài transaction, notify sau commit và các lỗi. |
| [QuestionServiceTest.java](../backend/src/test/java/com/wedu/exam_creation/question/usecase/QuestionServiceTest.java) | Kiểm prepare không ghi, lưu ID/review, mandatory transaction và lỗi Telegram. |
| [ExamPersistenceServiceTest.java](../backend/src/test/java/com/wedu/exam_creation/exam/usecase/ExamPersistenceServiceTest.java) | Commit/rollback writer qua Spring proxy, bank-only và thứ tự ghi. |
| [ExamTransactionTestSupport.java](../backend/src/test/java/com/wedu/exam_creation/exam/usecase/ExamTransactionTestSupport.java) | Recording transaction manager/annotation proxy dùng trong regression tests, không nối DB. |
| [development-decisions.md](development-decisions.md) | Ghi scope đã confirm và ngoại lệ cho ranh giới transaction. |
| [architecture.md](architecture.md) | Ranh giới prepare/write/notify và propagation. |
| [business-flows.md](business-flows.md) | Luồng ghi atomic và hành vi lỗi. |
| [current-status.md](current-status.md) | Trạng thái source/validation và giới hạn runtime chưa chứng nhận. |
| [module-map.md](module-map.md) | Quan hệ coordinator/writer/question service. |
| [source-catalog.md](source-catalog.md) | Symbols/constructor/DTO mới hoặc đổi. |
| [api-reference.md](api-reference.md) | Phân biệt DTO nội bộ mới và HTTP contract giữ nguyên. |
| [exam-generation-transaction-report.md](exam-generation-transaction-report.md) | Báo cáo implementation và kiểm tra. |

Các thay đổi làm bài và upload nhiều file có sẵn được giữ nguyên, không stage/commit/push.

## Validation

- `mvn -q "-DspotlessFiles=.*ExamUsecase.*,.*QuestionService.*,.*ExamPersistenceService.*,.*ExamTransactionTestSupport.*,.*ExamGeneratedDTO.*" spotless:apply` — đạt. Sau khai báo exception cuối trong test, chạy scoped Spotless cho ExamUsecaseTest lần nữa trước validation.
- `mvn -q "-Dtest=ExamUsecaseTest,ExamPersistenceServiceTest,QuestionServiceTest,ExamControllerTest,ExamServiceTest" test` — 102 tests, 0 failures/errors, 0 skipped.
- Regression qua Spring annotation proxy/recording transaction manager: AI ngoài transaction kể cả caller có transaction; caller được resume; writer active khi ghi, commit xong trước Telegram; rollback khi bước ghi lỗi; lỗi AI không gọi writer; lỗi Telegram không ném ngược sau khi đề lưu; không mở transaction ghi câu độc lập.
- `git diff --check`, inventory links và dãy số test mới — đạt.
- `mvn -q test` — exit 0; tổng 1510 tests, 1503 đạt, 0 failures/errors, 7 PaymentMongoIntegrationTest skipped vì thiếu WEDU_PAYMENT_TEST_MONGO_URI. Không có validation failure còn lại.
- Không chạy frontend build vì task không sửa frontend/HTTP contract. Không gọi MongoDB/DeepSeek/Telegram thật trong tests; không sleep chờ transaction hết hạn.

## Giới hạn

Regression tests kiểm tra Spring transaction interception/commit/rollback callbacks với dependency mock; không phải phép thử rollback trên Mongo Atlas thật và không dùng sleep/network. Chưa xác nhận latency hoặc transactionLifetimeLimitSeconds thực tế. Các nguyên nhân 251 khác như write conflict/failover vẫn có thể xảy ra; thay đổi này loại bỏ việc giữ transaction qua HTTP AI, không tuyên bố loại bỏ mọi TransientTransactionError. Không chạy migration, đổi schema/index/server settings hoặc gọi AI/Telegram thật. HTTP timeout của luồng sinh câu, empty-bank và validation count/order cũ nằm ngoài scope.
