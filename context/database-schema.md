# MongoDB schema và trạng thái dữ liệu

## Phân bổ lệnh hỏi khi tạo đề — 2026-12-21

Giữ nguyên collections/fields và kiểu Integer của questionsCount, matrix.selectedCount, matrixDetails.selectedCount. Với cấu hình tạo đề mới, Drafts.questionsCount biểu thị N lệnh hỏi. selectedCount luôn lưu số câu thực tế cả Drafts lẫn Exams. Trọng số đúng/sai 4 được quy đổi khi tính quota và khi hiển thị/xuất ma trận, options và questionIds lưu như cũ. Không backfill đề hay nháp cũ. Nháp cũ được sinh lại qua luồng tạo đề khi cần. [MatrixAllocation](../backend/src/main/java/com/wedu/exam_creation/common/util/MatrixAllocation.java).

## Users.accountType hết hạn PLUS — 2026-12-20

UserRepositoryImpl.expirePlusAccounts(now) dùng updateMulti với accountType=PLUS, plusExpiresAt khác null và <= now; cập nhật accountType=FREE, updatedAt=now. Giữ plusExpiresAt cũ và các field khác. UserIndexConfig tạo index non-unique {accountType:1,plusExpiresAt:1} cho collection Users khi ứng dụng sẵn sàng. Giá trị FREE được lưu tự động khi worker chạy, không yêu cầu chạy migration riêng. PLUS/null legacy tiếp tục có hiệu lực. [Repository](../backend/src/main/java/com/wedu/exam_creation/user/infrastructure/repository/UserRepositoryImpl.java), [index](../backend/src/main/java/com/wedu/exam_creation/user/infrastructure/UserIndexConfig.java).

## Dữ liệu làm đề — 2026-12-20

| Collection | Fields và quan hệ |
| --- | --- |
| QuestionAnswers | _id là Questions._id, answer, status, generationStatus, updatedAt (Instant/BSON Date), source/model/generatedAt, reviewedBy/reviewedAt, message, claimExpiresAt/claimToken, needsRegrade. Không lưu snapshot Questions hoặc revision. |
| ExamAttempts | _id UUID, userId/examId ObjectId, examName, submissionKey/hash, submittedAt, questions/responses (snapshot), result nhúng nullable {status, total Decimal128, scores [{questionId, earned, maximum, official, answer}], gradedAt}, status/message, needsRegrade, nextProcessAt/claimToken, shortAnswerEvaluations. |

Index ExamAttempts: unique userId+submissionKey, userId+submittedAt, needsRegrade+nextProcessAt, questions._id (BSON của questions.id). Index QuestionAnswers: generationStatus+claimExpiresAt, needsRegrade. _id bảo đảm duy nhất đáp án theo câu và lần làm bài. updatedAt tăng tối thiểu 1ms qua CAS, kể cả sửa trong cùng millisecond. Snapshot giữ S3 object key, DTO ký URL khi đọc. Fingerprint cache AI câu ngắn giữ question/response/answerId/updatedAt/approved/reference và graderVersion. ExamResults/resultId/scores cấp ngoài bị loại khỏi schema hiện tại. [Repository](../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImpl.java), [attempt document](../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/document/ExamAttemptDocument.java).

### Bảo trì khi nâng cấp

Với schema cũ trước refactor ba collection, giữ quyết định reset đã được user duyệt nếu còn field question trong QuestionAnswers hoặc history trong ExamAttempts. Với schema ba collection đã triển khai, giữ dữ liệu hiện có bằng cách gộp kết quả như dưới đây. Adapter từ chối startup nếu còn resultId hoặc scores cấp ngoài. Cần MongoDB hỗ trợ transaction và quyền tạo collection/index. Không tự reset hoặc drop collection lúc startup.

#### Chuyển đổi từ ExamResults sang result nhúng

Dừng mọi backend/worker đang ghi, xác nhận database đích và sao lưu hai collection ExamAttempts/ExamResults. Chạy đoạn sau trong mongosh trên database đó. Script kiểm tra các reference trước khi ghi, cập nhật từng document nguyên tử, có thể chạy lại nếu bị gián đoạn và kiểm tra kết quả trước khi cho phép xóa collection.

```javascript
const attempts = db.getCollection("ExamAttempts");
const results = db.getCollection("ExamResults");
const split = {
  $or: [{ resultId: { $exists: true } }, { scores: { $exists: true } }]
};

function embedded(attempt) {
  if (attempt.result != null) {
    throw new Error("Conflicting embedded result: " + attempt._id);
  }
  if (attempt.resultId == null) {
    if (["PROVISIONAL", "OFFICIAL"].includes(attempt.status)
        || (attempt.scores != null && (!Array.isArray(attempt.scores) || attempt.scores.length))) {
      throw new Error("Missing result reference: " + attempt._id);
    }
    return null;
  }
  const result = results.findOne({ _id: attempt.resultId });
  if (!result || attempt.resultId !== attempt._id
      || !["PROVISIONAL", "OFFICIAL"].includes(result.status)
      || result.totalScore == null || result.gradedAt == null
      || !Array.isArray(attempt.scores)) {
    throw new Error("Invalid split result: " + attempt._id);
  }
  return {
    status: result.status,
    total: result.totalScore,
    scores: attempt.scores,
    gradedAt: result.gradedAt
  };
}

// Preflight: verify each split attempt and reject orphaned result records.
attempts.find(split).forEach(embedded);
results.find({}).forEach(result => {
  const attempt = attempts.findOne({ _id: result._id });
  if (!attempt || (attempt.resultId !== result._id && attempt.result == null)) {
    throw new Error("Orphan result: " + result._id);
  }
});

attempts.find(split).forEach(attempt => {
  const result = embedded(attempt);
  const update = { $unset: { resultId: "", scores: "" } };
  if (result !== null) update.$set = { result };
  const updated = attempts.updateOne({
    _id: attempt._id,
    ...split
  }, update);
  if (updated.matchedCount !== 1) {
    throw new Error("Attempt changed during migration: " + attempt._id);
  }
});

if (attempts.countDocuments(split) !== 0) {
  throw new Error("Split attempt fields remain");
}
results.find({}).forEach(previous => {
  const result = attempts.findOne({ _id: previous._id })?.result;
  if (!result || result.status !== previous.status
      || EJSON.stringify(result.total) !== EJSON.stringify(previous.totalScore)
      || EJSON.stringify(result.gradedAt) !== EJSON.stringify(previous.gradedAt)
      || !Array.isArray(result.scores)) {
    throw new Error("Embedded result verification failed: " + previous._id);
  }
});
print("Embedded results verified. ExamResults can be dropped after backup review.");
```

Chỉ sau khi script báo thành công và đã kiểm tra bản sao lưu, chạy riêng `db.ExamResults.drop()`, rồi khởi động phiên bản backend mới. Giữ nguyên QuestionAnswers, ExamAttempts, Questions, Exams, Users và file S3. Chưa thực hiện dữ liệu thật.

## Model ma trận dùng chung — 2026-12-02

Drafts và Exams cùng dùng MatrixItemDocument/MatrixDetailItemDocument trong common/infrastructure/document cho matrix/matrixDetails. Giữ tên fields, kiểu dữ liệu và giá trị null/0; không đổi collection/index hoặc chạy migration. Tên Java trong metadata _class khi được ghi sẽ theo package common; regression test đọc các metadata draft/exam cũ và BSON không có metadata bằng MappingMongoConverter. Không giữ compatibility class ở package cũ. [MatrixItemDocument](../backend/src/main/java/com/wedu/exam_creation/common/infrastructure/document/MatrixItemDocument.java), [MatrixDetailItemDocument](../backend/src/main/java/com/wedu/exam_creation/common/infrastructure/document/MatrixDetailItemDocument.java).

## Chuẩn hóa email đầu vào và OTP email — 2026-12-02

AuthOtpRateLimits thêm email:String bằng _id email canonical. VerificationRepositoryImpl.reserveEmail ghi email khi insert và trong CAS update thành công. Bản ghi cũ thiếu email vẫn tương thích; không đổi index/TTL hoặc backfill DB thật.

## ExamAttempts.shortAnswerEvaluations — 2026-12-01

Field embedded mới, đọc tương thích document cũ thiếu field: List<ShortAnswerEvaluation> gồm questionId, fingerprint, graderVersion, accepted:boolean, reason, model, gradedAt. Chỉ lưu đánh giá thành công; lỗi nằm trong status/message/nextProcessAt hiện có của attempt. Fingerprint ràng buộc snapshot câu hỏi (có version), response, answerId/revision/nội dung và approved; graderVersion ràng buộc prompt/model. Mỗi câu giữ đánh giá hiện hành, thay khi reference/response/grader đổi; result/history hiện có giữ snapshot điểm và đáp án tham chiếu. Lưu sau mỗi câu bằng update có _id+claimToken và nextProcessAt > now, không ghi đè khi mất claim. Không collection/index/migration mới, không backfill bài OFFICIAL cũ; worker claim lease tăng60→360s cho AI chấm, failure nextProcessAt60s thay vì15s. [Validation](short-answer-ai-grading-report.md).

## Answer.content — 2026-11-29

Thêm field content:{template,variables:{math:Map<String,String>,image:Map<String,String>}} trong Answer được nhúng ở QuestionAnswers.answer, ExamAttempts.result.scores[].answer và các bản history. template dùng <math_N>/<img_N>; math chứa LaTeX, image chứa S3 object key, không lưu presigned URL. explanation:String legacy vẫn đọc được khi thiếu content. Không thêm collection/index hoặc chạy backfill/migration.

Đáp án mới từ AI/editor dùng content; thông tin chấm choice/statements/accepted/numericValue/tolerance/unit giữ nguyên. Khi trả DTO, content được dựng/ký URL trên bản sao cho cả điểm hiện tại và lịch sử; không sửa raw answer, revision hoặc signature lưu. Ảnh mới của moderator ở media/answers; không xóa ảnh cũ còn được lịch sử tham chiếu. [Sources/tests](answer-content-implementation-report.md).

## Trạng thái submit đồng bộ — 2026-11-29

Không thêm collection/field/index. ExamAttempts thêm giá trị PROCESSING trong status hiện có: lưu snapshot trước AI, claimToken/nextProcessAt là lease xử lý360s; thành công chuyển PROVISIONAL/OFFICIAL, lỗi thành WAITING_ANSWERS với result=null. Lease gián đoạn được giải phóng mà không tự gọi AI. Claim worker không lấy PROCESSING.

QuestionAnswers placeholder chưa có answer thì status=null, generationStatus=QUEUED; claim RUNNING có lease60s. Chỉ finishAnswer với nội dung hợp lệ mới đặt READY/PENDING_REVIEW; thất bại FAILED/UNKNOWN có status=null. Danh sách moderator lọc READY, answer!=null và status PENDING_REVIEW/NEEDS_ATTENTION, nên placeholder cũ cũng không xuất hiện. Retry chủ động chỉ reset FAILED/UNKNOWN khi answer=null, không reset RUNNING hoặc đáp án đã có. Claim token/revision tiếp tục ngăn ghi đè kết quả đồng thời. Không chạy migration/backfill hoặc sửa DB thật. [Bằng chứng và validation](practice-synchronous-submit-report.md).

## QuestionAnswers và ExamAttempts — 2026-11-29

- `QuestionAnswers`: `_id = questionId:contentVersion` (unique), question snapshot, answer (choice/statements/accepted/numericValue/tolerance/unit/content và explanation legacy), status null trước khi có đáp án hoặc PENDING_REVIEW/APPROVED/NEEDS_ATTENTION, generationStatus QUEUED/RUNNING/READY/FAILED/UNKNOWN, revision, source AI/MODERATOR, model/generatedAt, reviewer/time/message và claim lease. Index generationStatus+claimExpiresAt. Không thêm đáp án vào Questions.
- `ExamAttempts`: UUID `_id`, userId/examId lưu ObjectId (Java String), examName, submissionKey/hash, snapshot questions/responses, submittedAt, status PROCESSING/WAITING_ANSWERS/PROVISIONAL/OFFICIAL, result/history, message, nextProcessAt/claimToken. Unique userId+submissionKey; indexes userId+submittedAt và status+nextProcessAt. Không lưu bài trước lúc nộp.
- Snapshot giữ nội dung/options/thứ tự/S3 key, phiên bản hash; result giữ answerId/revision/đáp án dùng chấm. Index tạo khi khởi tạo adapter; không backfill hoặc sửa DB thật trong lượt triển khai. [Entity/document và các lưu ý](practice-implementation-report.md).

## Persistence sau gỡ refund — 2026-11-19

Source còn14 root @Document collections; RefundRequests/RefundAccounts/RefundAiReceipts không còn model/index/runtime access. Không chạy drop collection, cleanup DB thật hoặc migration trong task này. PaymentOrderEntity/Document bỏ plusStartsAt/refundedAt/plusLegacyProtected; PaymentEmailEntity/Document bỏ refundId/message. Dữ liệu legacy vẫn có thể còn các field này trong Mongo vì update payment dùng dotted paths, không replace document.

PaymentEmails.claimEmail thêm điều kiện raw refundId=null để không gửi email refund cũ như payment. Payment storage migration bỏ coverage/ghi RefundAccounts; vẫn chuyển embedded VNPay/userId ObjectId và unset refundTracked legacy khi migration được vận hành chủ động. Các extra field refund khác không bị tự xóa. User.accountType/plusExpiresAt, order.status/paidAt/plusExpiresAt/vnpayTransaction giữ nguyên. Không thêm migration phá hủy dữ liệu. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md).

## Payment embedded VNPay - 2026-11-18

[PaymentOrderDocument](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/document/PaymentOrderDocument.java) declares 16 root fields: _id:String, idempotencyKeyHash:String, userId:BSON ObjectId (Java String), email:String, amount:long, durationDays:int, status:String, createdAt/expiresAt/paidAt/plusStartsAt/plusExpiresAt/refundedAt:Instant, revision:long, plusLegacyProtected:boolean, vnpayTransaction:embedded object.

[VnpayTransactionDocument](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/document/VnpayTransactionDocument.java) has transactionNo/responseCode/transactionStatus:String and lastVerifiedAt:Instant. It has no @Document, ID annotation or id property and creates no root collection. VnpayTransactionEntity has the same four fields. Index on PaymentOrders.vnpayTransaction.transactionNo replaces the former flat index. Existing order date/status/idempotency/user+paidAt indexes remain. No TTL deletion.

clientIp/manualReview/refundTracked and flat provider fields are removed from PaymentOrders. PaymentEmails.manualReview remains a snapshot. Migration preserves plusLegacyProtected and legacy AI evidence; it embeds compatible data from flat/nested/intermediate split layouts, rejects conflicts, verifies the nested copy, then removes the corresponding split source in the same transaction. It never drops the old collection or deletes orphan provider records. [Migration details](payment-storage-refactor-report.md). Deployed schema remains unverified.

## Auth OTP/Google — 2026-11-13

- Users dùng trực tiếp email đã trim/lowercase (không biến đổi dấu chấm/+ Gmail), unique index đầy đủ trên email. Không dùng field dẫn xuất cho kiểm tra tồn tại. googleSubject nullable có unique partial index, chỉ kiểm tra liên kết sau lookup email. loginMethod LOCAL/GOOGLE/MIXED: LOCAL có mật khẩu liên kết Google thành MIXED; Google-only giữ GOOGLE. Link cập nhật riêng googleSubject/loginMethod/updatedAt và kiểm role/active, giữ password/PLUS.
- AuthVerifications: _id=SHA256(token ngẫu nhiên256bit), purpose LOCAL_REGISTER/GOOGLE_REGISTER/GOOGLE_LINK/HANDOFF, email/username, hashedPassword BCrypt khi LOCAL, googleSubject/userId khi cần, bindingHash cho handoff, authoritativeEmail, otpHash HMAC-SHA256, attempts/ready/consumed/revision, expiresAt/otpExpiresAt/resendAt. Không lưu OTP/mật khẩu thô/JWT. TTL expiresAt0s; OTP5 phút/session30 phút/handoff60 giây.
- AuthOtpRateLimits: _id=email đã chuẩn hóa, sentAt danh sách thời điểm gửi trong rolling60 phút, resendAt, revision, expiresAt. CAS reserve trước gửi, max5/60 phút và120 giây; TTL expiresAt0s sau2 giờ không hoạt động. Gửi lỗi vẫn tính quota/cooldown.

[AuthIndexConfig](../backend/src/main/java/com/wedu/exam_creation/auth/infrastructure/AuthIndexConfig.java) fail startup nếu email chưa chuẩn hóa hoặc còn index dẫn xuất cũ; lỗi hướng dẫn bật --auth.migration.enabled=true. [AuthMigrationUsecase](../backend/src/main/java/com/wedu/exam_creation/auth/usecase/AuthMigrationUsecase.java) preflight toàn bộ dữ liệu trước ghi; repository partial update Users.email/loginMethod và unset emailKey, drop legacy index, giữ opaque _id/password/role/PLUS. Không thêm collection/schema đích. AuthMigrationRunner mặc định tắt và chạy trước index guard khi bật; AuthIndexConfig tạo/reuse unique/TTL indexes sau đó. Thay hoàn toàn script JS đã xóa. [Validation](auth-java-migration-implementation-report.md).

## Refund persistence — 2026-11-09

**Đã gỡ khỏi phạm vi KLTN ngày 2026-11-19.** Không còn route, service, job hoặc model runtime của flow này. Dữ liệu lịch sử không bị xóa trên DB thật. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md) ghi nhận phạm vi hiện hành; [báo cáo cũ](refund-implementation-report.md) chỉ là lịch sử triển khai.

## Snapshot hiện tại — 2026-11-06

Đối chiếu source/config tại commit `abcde6e`. Có **12 root collections** theo @Document hiện tại; embedded models không được tính thành collection riêng. PaymentOrders/PaymentEmails và Users.plusExpiresAt đã có code. Đây là schema suy ra từ source; chưa truy vấn database hoặc xác minh index/topology thật.

Các mục có ngày cũ là bằng chứng lịch sử của từng lần triển khai; khi mâu thuẫn, dùng snapshot hiện tại và source được dẫn. Không suy ra production hoặc kiểm thử end-to-end đã đạt từ việc có code.

## Quản lý usage/budget AI — 2026-11-01

Hai collection mới, không backfill hoặc đổi Questions/QuestionsReview:

| Collection/document | Fields |
| --- | --- |
| `AiUsage` / AiUsageDocument | `_id:String` UUID nội bộ; createdAt:Instant (lúc bắt đầu); model:String; outcome:String = STARTED/RECEIVED/FAILED; usageKnown:boolean; inputTokens/outputTokens/cacheHitTokens/totalTokens:long; estimatedCostUsd:BigDecimal; pricingVersion:String; inputCacheHitPrice/inputCacheMissPrice/outputPrice:BigDecimal (USD/triệu token) |
| `AiBudget` / AiBudgetDocument | `_id:String` cố định global; revision:long; monthlyBudgetUsd:BigDecimal nullable; monthlyTokenQuota:Long nullable |

Tất cả BigDecimal trên document có `@Field(targetType=DECIMAL128)`. AiUsage có hai index non-unique `{createdAt:1}` và `{model:1,createdAt:1}`, được repository tạo lazy bằng createIndex khi đọc/ghi usage lần đầu; không phụ thuộc auto-index-creation. Không TTL hoặc cleanup lịch sử. `_id` mặc định Mongo giữ tính unique của cấu hình global. Sửa budget dùng findAndModify với `_id + revision`, tăng revision; khởi tạo dùng insert chống hai admin tạo đồng thời.

STARTED/FAILED hoặc response không có usage hợp lệ là usageKnown=false; số 0 trong trường cộng dồn không đại diện hóa đơn thực bằng 0. Aggregation trả unknownUsageRequests riêng. RECEIVED chỉ nghĩa nhận được JSON provider, không chứng minh nội dung câu hỏi hợp lệ/lưu thành công. Chi phí ghi độc lập transaction câu hỏi (NOT_SUPPORTED) nên không rollback theo Questions. Hạn mức tháng tính từ query theo Asia/Ho_Chi_Minh, không có collection bộ đếm/reset/reservation.

Bằng chứng: [documents](../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/document/AiUsageDocument.java), [budget](../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/document/AiBudgetDocument.java), [repository](../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/repository/AiUsageRepositoryImpl.java). Schema/index production và durability trên Mongo thật chưa xác nhận.

## Kiểm duyệt câu hỏi AI — 2026-10-31

QuestionsReview thêm `regenerationCount:int` (0–4 khi còn chờ) và `revision:long` (tăng sau append/edit snapshot). Field thiếu được đọc là 0; query revision 0 chấp nhận missing/null. Không thêm collection/index/migration. Khi thao tác với câu PENDING_REVIEW thiếu review, khởi tạo bằng upsert setOnInsert trong transaction; không backfill hàng loạt.

regeneratedQuestions chứa tối đa 4 snapshot theo thứ tự sinh thành công; ID snapshot giữ ID gốc, metadata lấy từ câu gốc, status PENDING_REVIEW, có createdAt/updatedAt và content/options với model riêng. Editor chỉ thay snapshot cuối, giữ createdAt và bộ đếm, tăng revision. Nội dung Questions không thay trước khi duyệt, nhưng updatedAt tăng khi append/edit snapshot để chặn request cũ.

Duyệt cập nhật Questions.status=APPROVED và lấy question/options của snapshot cuối nếu có, giữ _id/metadata/createdAt. Từ chối lần 5 giữ nội dung gốc, status=NEEDS_CONSIDERATION. Cả hai xóa QuestionsReview trong cùng Mongo transaction. Số lượt 5 chỉ còn trong response vì review đã xóa; không có lịch sử/audit sau kết thúc. AI lỗi không ghi. Placeholder/S3 keys giữ nguyên, không persist presigned URL. Không lọc status khi sinh đề.

[Review model](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/QuestionReviewDocument.java), [review adapter](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/repository/QuestionReviewRepositoryImpl.java), [question adapter](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/repository/QuestionRepositoryImpl.java).


## Cập nhật nội dung câu hỏi chờ duyệt — 2026-10-29

Không thêm collection/field/index. Questions.question và options vẫn ContentDocument `{template, variables:{math,image}}`; updatedAt đã có. AI sinh mô tả text trong image map; khi moderator lưu với file hợp lệ, chỉ sau conditional update thành công mô tả được thay bằng `media/questions/{questionId}/<uuid>.<extension>`. Ảnh cũ theo media/ convention giữ nguyên nếu không thay. Không lưu mô tả vào field riêng hoặc presigned URL. Variables không còn tham chiếu bị loại khỏi content khi lưu. Status vẫn PENDING_REVIEW, không thay metadata/createdAt, không append QuestionsReview snapshot. Query guard `_id + status + updatedAt` chống editor cũ ghi đè; timestamp mới ít nhất tăng 1 ms khi cần. Các đề có thể dùng lại media nên không xóa object cũ.

Bằng chứng: [repository updatePendingContent](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/repository/QuestionRepositoryImpl.java), [edit usecase](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/EditPendingQuestionUsecase.java), [reference convention](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/QuestionImageReference.java). GET pending bổ sung updatedAt là DTO HTTP, không thêm field DB.

## Collection câu hỏi cần duyệt — 2026-10-26

Collection QuestionsReview (tên hiện tại trong @Document của source) dùng QuestionReviewDocument: id:String @Id trùng Questions._id; regeneratedQuestions:List<RegeneratedQuestionDocument> embedded, mặc định []. Domain QuestionReviewEntity dùng List<RegeneratedQuestionEntity>. Snapshot có đầy đủ fields như Question: id, chapterId, lessonId, exerciseType, difficultyLevel, learningOutcomes, questionType, status, question, options, createdAt, updatedAt. Content/Variables có model riêng trong questionReview, giữ template và math/image maps cùng placeholders. chapterId/lessonId snapshot giữ FieldType.OBJECT_ID, id giữ @Id; snapshot không @Document, @Indexed hoặc @CompoundIndex. Không collection/index mới cho snapshot. QuestionReviewMapper tự map nội bộ; không phụ thuộc model question.

Bằng chứng: [QuestionReviewDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/QuestionReviewDocument.java), [RegeneratedQuestionEntity](../backend/src/main/java/com/wedu/exam_creation/questionReview/domain/entity/RegeneratedQuestionEntity.java), [RegeneratedQuestionDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/RegeneratedQuestionDocument.java), [QuestionReviewMapper](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/mapper/QuestionReviewMapper.java).

## Trạng thái câu hỏi — 2026-10-26

Collection Questions thêm status: String, không default/index. Parse = APPROVED; AI = PENDING_REVIEW. QuestionMapper ánh xạ QuestionEntity ↔ QuestionDocument; legacy thiếu field đọc là null (chưa xác định), không migration/backfill.

Bằng chứng: [QuestionService](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java), [QuestionDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/QuestionDocument.java).

## Kiểm duyệt tệp không đổi schema — 2026-10-25

Không thêm collection/field/index, submission, audit hoặc receipt S3. Sự hiện diện trong `question-files/` là hàng chờ; approve import rồi xóa, reject xóa rồi email. Không lưu APPROVED/REJECTED/reviewer/reason/email delivery. DTO approve {questionIds,fileDeleted,message} và reject {key,reason} là contract HTTP, không phải document. cleanupKeys frontend là bộ nhớ phiên, không bảo đảm idempotency xuyên moderator/restart/mất phản hồi. [ModeratorUsecase](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java), [API](api-reference.md#duyệttừ-chối-tệp--2026-10-25).


## Phạm vi

Đây là schema suy ra trực tiếp từ **document classes và repository**, đối chiếu 2026-11-06, không phải dump database. Không kết nối MongoDB; dữ liệu/index/version thực đều **unknown**. Collection nằm trong [application.yml](../backend/src/main/resources/application.yml) với database cấu hình `test001`, MongoDB SRV. Repository dùng MongoTemplate; [MongoConfig](../backend/src/main/java/com/wedu/exam_creation/config/MongoConfig.java) tạo MongoTransactionManager.

Các mục field phía dưới trích tên/Java type, không đưa dữ liệu người dùng/secrets. `@Id String id` là property Java ánh xạ `_id`; annotations ObjectId được ghi rõ, không mặc định mọi String BSON đều lưu như nhau. `List<>`/Map là embedded data, không phải collection riêng nếu không có `@Document`.

## Collections và references

| Collection | Root document / domain | Embedded / reference / invariant |
| --- | --- | --- |
| Users | [UserDocument](../backend/src/main/java/com/wedu/exam_creation/user/infrastructure/document/UserDocument.java) / UserEntity | Avatar local là S3 key; Google service ghi URL. role, loginMethod, accountType là String, isActive là Boolean. |
| Chapters | [ChapterDocument](../backend/src/main/java/com/wedu/exam_creation/chapter/infrastructure/document/ChapterDocument.java) / ChapterEntity | Embedded lessons[].bankStats[]; lesson ID do code tạo. Field timestamp thực tên `createAt`, không đổi thành createdAt trong docs. |
| Questions | [QuestionDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/QuestionDocument.java) / QuestionEntity | chapterId→Chapters, lessonId→embedded lesson. Hai ref annotated OBJECT_ID. Embedded content/options/variables. |
| QuestionsReview | [QuestionReviewDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/QuestionReviewDocument.java) | _id→Questions._id (cùng kiểu @Id String); regeneratedQuestions[] embedded RegeneratedQuestionDocument thuộc questionReview, ban đầu rỗng. Chỉ tạo khi insert PENDING_REVIEW. |
| Drafts | [DraftDocument](../backend/src/main/java/com/wedu/exam_creation/draft/infrastructure/document/DraftDocument.java) / DraftEntity | userId annotated OBJECT_ID→Users; chapter/lesson snapshot chứa ID, name và matrix/details. |
| Exams | [ExamDocument](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/document/ExamDocument.java) / ExamEntity | userId→Users; chapter/lesson snapshot; groups questionType/difficultyLevel/questionIds. questionIds annotated OBJECT_ID→Questions. |
| RefreshTokens | [RefreshTokenDocument](../backend/src/main/java/com/wedu/exam_creation/refreshToken/infrastructure/document/RefreshTokenDocument.java) / RefreshTokenEntity | jti, userId OBJECT_ID→Users, expiresAt/issuedAt. Lưu metadata, không lưu refresh JWT plaintext trong document. |
| PasswordResetToken | [PasswordResetTokenDocument](../backend/src/main/java/com/wedu/exam_creation/passwordResetToken/infrastructure/document/PasswordResetTokenDocument.java) / PasswordResetTokenEntity | tokenHash SHA-256, userId String không annotation OBJECT_ID, expiryDate, used, createdAt. |
| AiBudget | [AiBudgetDocument](../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/document/AiBudgetDocument.java) | Cấu hình giới hạn chung, revision chống ghi đè. |
| AiUsage | [AiUsageDocument](../backend/src/main/java/com/wedu/exam_creation/ai/infrastructure/document/AiUsageDocument.java) | Usage/outcome/giá snapshot và chi phí ước tính. |
| PaymentOrders | [PaymentOrderDocument](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/document/PaymentOrderDocument.java) | Random64hex _id, hash idempotency riêng; userId→Users; expiry5 phút cho đơn mới, không TTL xóa. |
| PaymentEmails | [PaymentEmailDocument](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/document/PaymentEmailDocument.java) | Outbox _id=orderId:status, lease/retry và sentAt. |

```mermaid
erDiagram
  Users ||--o{ Drafts : userId
  Users ||--o{ Exams : userId
  Users ||--o{ RefreshTokens : userId
  Users ||--o{ PasswordResetToken : userId
  Users ||--o{ PaymentOrders : userId
  PaymentOrders ||--o{ PaymentEmails : orderId
  Chapters ||--o{ Questions : chapterId_lessonId
  Questions }o--o{ Exams : questionIds
  Questions ||--o| QuestionsReview : same_id
```

Đây là quan hệ logic do code sử dụng, **không phải foreign-key constraint MongoDB**. Lesson/matrix/content là embedded. Exam snapshot không copy body câu hỏi; đọc đề phụ thuộc Questions còn tồn tại. Bằng chứng: [ExamUsecase.getExamById/generateExam](../backend/src/main/java/com/wedu/exam_creation/exam/usecase/ExamUsecase.java), [ExamResponseDTOMapper](../backend/src/main/java/com/wedu/exam_creation/exam/dto/mapper/ExamResponseDTOMapper.java).

## Trạng thái và transitions được xác minh

| Dữ liệu | Giá trị/transitions có trong source | Điều không được suy ra |
| --- | --- | --- |
| User local | create active=true,ROLE_TEACHER,FREE; admin lock/unlock/đổi role | plusExpiresAt nullable; role/password dùng partial update để không ghi đè entitlement đã thanh toán. |
| User Google | loginMethod GOOGLE, ROLE_USER, active=true; picture URL | accountType/timestamps không set tại create branch; không mặc định FREE. |
| accountType | FREE/PLUS là String; DTO trả quyền hiệu lực theo plusExpiresAt | Không phải Spring role. PLUS/null giữ legacy; PLUS hết hạn đọc thành FREE; grant chỉ sau kết quả payment hợp lệ. |
| Reset token | used=false → used=true; expiryDate now+15m; request mới xóa token cũ của user | Cleanup TTL không phải logic expiry; chưa atomic consume. |
| Refresh metadata | save khi local auth → delete lúc logout/thu hồi | Không thấy refresh rotation hoặc access blacklist. |
| Draft/exam | Suy ra giai đoạn từ cấu trúc chapters/matrix/details hoặc document có tồn tại | Không có status DRAFT/FINAL/PUBLISHED/PROCESSING. |
| File/câu hỏi/AI | File là S3 object; Question.status: parse APPROVED, AI PENDING_REVIEW | Có trạng thái ban đầu APPROVED/PENDING_REVIEW; chưa có REJECTED, source, reviewer, submittedBy hoặc review audit. |
| Giao dịch tiền | PaymentOrders/PaymentEmails; PENDING/SUCCEEDED/FAILED/CANCELLED/EXPIRED | Mongo transaction + revision và outbox; không có refund/invoice thuế. |

Bằng chứng: [UserUsecase](../backend/src/main/java/com/wedu/exam_creation/user/usecase/UserUsecase.java), [CustomOAuth2UserService](../backend/src/main/java/com/wedu/exam_creation/security/infrastructure/service/CustomOAuth2UserService.java), [PasswordResetTokenUsecase](../backend/src/main/java/com/wedu/exam_creation/passwordResetToken/usecase/PasswordResetTokenUsecase.java), [AuthUsecase](../backend/src/main/java/com/wedu/exam_creation/auth/usecase/AuthUsecase.java), [QuestionService](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java), document catalogue bên dưới.

## Index, timestamps và consistency

- QuestionDocument: unique compound `chapter_lesson_idx={chapterId:1,lessonId:1}`; individual `@Indexed` trên exerciseType/difficultyLevel/questionType. Nếu unique index thực tồn tại sẽ giới hạn một câu mỗi chương/bài; chưa truy DB để xác minh.
- PasswordResetTokenDocument: `@Indexed(expireAfter="10m")` trên expiryDate. Use case đã đặt expiryDate now+15m; TTL cleanup nếu index tồn tại xảy ra sau expiryDate, không làm token hợp lệ thêm 10 phút.
- Chưa thấy bật auto-index-creation hoặc migration/index provisioning trong source; không khẳng định annotation đã được apply. Chưa thấy unique annotation cho Users.email; duplicate check trong service không thay unique constraint khi race.
- Timestamp là Instant; repository question/chapter/user update đặt thủ công trong nhiều nhánh. Có CreatedDate/LastModifiedDate annotations nhưng chưa thấy EnableMongoAuditing; không giả định timestamps luôn được tự cập nhật ở mọi save.
- Draft/exam read/delete có owner query; bulk matrix write chỉ lọc draft ID, use case nạp owner trước. ID conversions dùng cả String/ObjectId, cần theo repository thật khi sửa.
- Chapter merge theo name toàn cục, lesson merge theo name trong chapter; bankStats merge bằng metadata. AI insert chưa gọi chapter service để cập nhật bankStats.
- User delete chỉ xóa user/refresh metadata trong luồng hiện tại; chưa cascade draft/exam/reset/media. Exam delete không xóa ngân hàng câu.

Bằng chứng: [QuestionDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/QuestionDocument.java), [PasswordResetTokenDocument](../backend/src/main/java/com/wedu/exam_creation/passwordResetToken/infrastructure/document/PasswordResetTokenDocument.java), [UserRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/user/infrastructure/repository/UserRepositoryImpl.java), [DraftRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/draft/infrastructure/repository/DraftRepositoryImpl.java), [ChapterRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/chapter/infrastructure/repository/ChapterRepositoryImpl.java), [QuestionRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/repository/QuestionRepositoryImpl.java), [ExamRepositoryImpl](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/repository/ExamRepositoryImpl.java).

## S3 object data ngoài MongoDB

`avatars/`, `question-files/<subject>/`, `media/` là prefixes, không phải moderation states. Avatar UUID key; DOCX key `question-files/<subject>/<email>-<PascalCaseName>.docx`, bỏ path gốc và dấu tiếng Việt trong filename. Cùng bộ giá trị có thể ghi đè cùng key; subject được ghép trực tiếp. Chưa thấy S3 object metadata về reviewer/status/owner; email trong key không thay record submission.

`S3ObjectInfo` là **response DTO, không phải Mongo document**: key:String, fileName:String, size:Long, lastModified:Instant, presignedUrl:String. Frontend [QuestionFileEntity](../frontend/domain/entities/questionFile.entity.ts) dùng size:number và lastModified:string. `listQuestionFiles` duyệt continuation token, bỏ folder-marker, sinh signed download URL 60 phút với Content-Disposition attachment; URL chỉ sinh lúc đọc, không lưu vào Mongo.

Nguồn: [S3ObjectInfo](../backend/src/main/java/com/wedu/exam_creation/storage/dto/response/S3ObjectInfo.java), [S3Service](../backend/src/main/java/com/wedu/exam_creation/storage/service/S3Service.java), [StorageController](../backend/src/main/java/com/wedu/exam_creation/storage/controller/StorageController.java), [ModeratorUsecase](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ModeratorUsecase.java). Không thêm collection/schema review trong source hiện tại. Image variable maps và exporter vẫn dùng key→presigned URL→Base64 như trước.
## Danh mục field của toàn bộ document classes

Các bảng sau được đối chiếu trực tiếp declaration trong source; default initializer chỉ là khởi tạo Java, không phải database validator/default. Entity/DTO catalogue và API nằm trong [module-map.md](module-map.md).

### BankStatDocument — embedded class

Source: [BankStatDocument](../backend/src/main/java/com/wedu/exam_creation/chapter/infrastructure/document/BankStatDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `exerciseType` | `String` | — |
| `difficultyLevels` | `List<String>` | `@Builder.Default` |
| `learningOutcomes` | `List<String>` | `@Builder.Default` |
| `questionType` | `String` | — |
| `count` | `Integer` | `@Builder.Default` |

### ChapterDocument — collection `Chapters`

Source: [ChapterDocument](../backend/src/main/java/com/wedu/exam_creation/chapter/infrastructure/document/ChapterDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `id` | `String` | `@Id` |
| `subject` | `String` | — |
| `name` | `String` | — |
| `lessons` | `List<LessonDataDocument>` | `@Builder.Default` |
| `createAt` | `Instant` | `@CreatedDate` |
| `updatedAt` | `Instant` | `@LastModifiedDate` |

### LessonDataDocument — embedded class

Source: [LessonDataDocument](../backend/src/main/java/com/wedu/exam_creation/chapter/infrastructure/document/LessonDataDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `id` | `String` | — |
| `name` | `String` | — |
| `bankStats` | `List<BankStatDocument>` | `@Builder.Default` |

### ChapterDraftDocument — embedded class

Source: [ChapterDraftDocument](../backend/src/main/java/com/wedu/exam_creation/draft/infrastructure/document/ChapterDraftDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `id` | `String` | `@Builder.Default` |
| `name` | `String` | — |
| `lessons` | `List<LessonDraftDocument>` | `@Builder.Default` |

### DraftDocument — collection `Drafts`

Source: [DraftDocument](../backend/src/main/java/com/wedu/exam_creation/draft/infrastructure/document/DraftDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `id` | `String` | `@Id` |
| `userId` | `String` | `@Field(targetType = FieldType.OBJECT_ID)` |
| `examName` | `String` | — |
| `questionsCount` | `Integer` | — |
| `questionTypes` | `List<String>` | `@Builder.Default` |
| `chapters` | `List<ChapterDraftDocument>` | `@Builder.Default` |
| `createdAt` | `Instant` | `@CreatedDate` |
| `updatedAt` | `Instant` | `@LastModifiedDate` |

### LessonDraftDocument — embedded class

Source: [LessonDraftDocument](../backend/src/main/java/com/wedu/exam_creation/draft/infrastructure/document/LessonDraftDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `id` | `String` | `@Builder.Default` |
| `name` | `String` | — |
| `matrix` | `List<MatrixItemDocument>` | `@Builder.Default` |
| `matrixDetails` | `List<MatrixDetailItemDocument>` | `@Builder.Default` |

### MatrixDetailItemDocument — embedded class

Source: [MatrixDetailItemDocument](../backend/src/main/java/com/wedu/exam_creation/common/infrastructure/document/MatrixDetailItemDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `exerciseType` | `String` | — |
| `difficultyLevel` | `String` | — |
| `learningOutcome` | `String` | — |
| `questionType` | `String` | — |
| `selectedCount` | `Integer` | — |

### MatrixItemDocument — embedded class

Source: [MatrixItemDocument](../backend/src/main/java/com/wedu/exam_creation/common/infrastructure/document/MatrixItemDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `questionType` | `String` | — |
| `difficultyLevel` | `String` | — |
| `selectedCount` | `Integer` | — |

### ChapterExamDocument — embedded class

Source: [ChapterExamDocument](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/document/ChapterExamDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `id` | `String` | `@Builder.Default` |
| `name` | `String` | — |
| `lessons` | `List<LessonExamDocument>` | `@Builder.Default` |

### ExamDocument — collection `Exams`

Source: [ExamDocument](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/document/ExamDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `id` | `String` | `@Id` |
| `userId` | `String` | `@Field(targetType = FieldType.OBJECT_ID)` |
| `name` | `String` | — |
| `chapters` | `List<ChapterExamDocument>` | — |
| `questions` | `List<QuestionExamDocument>` | — |
| `createdAt` | `Instant` | `@CreatedDate` |
| `updatedAt` | `Instant` | `@LastModifiedDate` |

### LessonExamDocument — embedded class

Source: [LessonExamDocument](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/document/LessonExamDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `id` | `String` | `@Builder.Default` |
| `name` | `String` | — |
| `matrix` | `List<MatrixItemDocument>` | `@Builder.Default` |
| `matrixDetails` | `List<MatrixDetailItemDocument>` | `@Builder.Default` |

### QuestionExamDocument — embedded class

Source: [QuestionExamDocument](../backend/src/main/java/com/wedu/exam_creation/exam/infrastructure/document/QuestionExamDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `questionType` | `String` | — |
| `difficultyLevel` | `String` | — |
| `questionIds` | `List<String>` | `@Field(targetType = FieldType.OBJECT_ID)` |

### PasswordResetTokenDocument — collection `PasswordResetToken`

Source: [PasswordResetTokenDocument](../backend/src/main/java/com/wedu/exam_creation/passwordResetToken/infrastructure/document/PasswordResetTokenDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `id` | `String` | `@Id` |
| `tokenHash` | `String` | — |
| `userId` | `String` | — |
| `expiryDate` | `Instant` | `@Indexed(expireAfter = "10m")` |
| `used` | `boolean` | — |
| `createdAt` | `Instant` | — |

### ContentDocument — embedded class

Source: [ContentDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/ContentDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `template` | `String` | — |
| `variables` | `VariablesDocument` | `@Builder.Default` |

### QuestionDocument — collection `Questions`

Source: [QuestionDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/QuestionDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `id` | `String` | `@Id` |
| `chapterId` | `String` | `@Field(targetType = FieldType.OBJECT_ID)` |
| `lessonId` | `String` | `@Field(targetType = FieldType.OBJECT_ID)` |
| `exerciseType` | `String` | `@Indexed` |
| `difficultyLevel` | `String` | `@Indexed` |
| `learningOutcomes` | `List<String>` | `@Builder.Default` |
| `questionType` | `String` | `@Indexed` |
| `status` | `String` | APPROVED/PENDING_REVIEW; legacy null |
| `question` | `ContentDocument` | — |
| `options` | `List<ContentDocument>` | `@Builder.Default` |
| `createdAt` | `Instant` | `@CreatedDate` |
| `updatedAt` | `Instant` | `@LastModifiedDate` |

### VariablesDocument — embedded class

Source: [VariablesDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/VariablesDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `math` | `Map<String, String>` | `@Builder.Default` |
| `image` | `Map<String, String>` | `@Builder.Default` |

### RefreshTokenDocument — collection `RefreshTokens`

Source: [RefreshTokenDocument](../backend/src/main/java/com/wedu/exam_creation/refreshToken/infrastructure/document/RefreshTokenDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `id` | `String` | `@Id` |
| `jti` | `String` | — |
| `userId` | `String` | `@Field(targetType = FieldType.OBJECT_ID)` |
| `expiresAt` | `Instant` | — |
| `issuedAt` | `Instant` | — |

### UserDocument — collection `Users`

Source: [UserDocument](../backend/src/main/java/com/wedu/exam_creation/user/infrastructure/document/UserDocument.java).

| Field | Java type | Mapping annotation |
| --- | --- | --- |
| `id` | `String` | `@Id` |
| `email` | `String` | — |
| `hashedPassword` | `String` | — |
| `username` | `String` | — |
| `role` | `String` | — |
| `loginMethod` | `String` | — |
| `avatarUrl` | `String` | — |
| `isActive` | `Boolean` | — |
| `accountType` | `String` | — |
| `createdAt` | `Instant` | `@CreatedDate` |
| `updatedAt` | `Instant` | `@LastModifiedDate` |
| `plusExpiresAt` | `Instant` | Nullable; hạn PLUS, null giữ legacy |


## Backend payment persistence — 2026-11-05

Users adds nullable Instant plusExpiresAt. Legacy PLUS/null remains effective; expired PLUS is read as FREE. PaymentOrders stores random64hex _id, idempotencyKeyHash=SHA256(userId+":"+key), userId/email snapshot, amount=20000,durationDays=30,status,createdAt,expiresAt,paidAt,plusExpiresAt,transactionNo,responseCode,transactionStatus,clientIp,manualReview,revision,lastVerifiedAt. Legacy orders use deterministic _id; request lookup falls back to that _id. No migration/backfill.

PaymentEmails stores _id=orderId:status,orderId,email,status,plusExpiresAt,manualReview,attempts,nextAttemptAt,sentAt,leaseToken. Indexes: PaymentOrders(idempotencyKeyHash) unique+sparse, PaymentOrders(status,expiresAt), PaymentEmails(sentAt,nextAttemptAt); no TTL deletion. Mongo transaction and conditional revision atomically save order, entitlement and outbox. Late verified success may promote EXPIRED/FAILED/CANCELLED to SUCCEEDED; SUCCEEDED cannot be downgraded. Deleting a record removes its reconciliation/idempotency evidence. [Documents](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/document/PaymentOrderDocument.java), [repository](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/repository/PaymentRepositoryImpl.java).

## ADMIN transaction lookup indexes — 2026-11-08

No collection or field additions. PaymentOrders remains the local source; status is the stored value and email is its purchase snapshot. Lookup does not write lastVerifiedAt or provider results.

[AdminTransactionIndexConfig.indexes](../backend/src/main/java/com/wedu/exam_creation/payment/infrastructure/AdminTransactionIndexConfig.java) creates non-unique indexes (createdAt DESC,_id DESC), (status ASC,createdAt DESC,_id DESC) and (transactionNo ASC) at ApplicationReadyEvent, independent of payment.vnpay.enabled. Existing indexes remain. Requires Mongo index-creation permission; no backfill/TTL. Production index presence/performance has not been verified. Literal contains-email matching may still scan.
