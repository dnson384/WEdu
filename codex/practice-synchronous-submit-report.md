# Submit đồng bộ đáp án và điểm — 2026-11-29

## Phạm vi và behavior

User đã confirm: làm bài → submit → backend lấy đáp án đúng phiên bản, gọi AI nếu chưa có → chấm → trả đầy đủ đáp án/điểm → FE mới chuyển trang. Trước đây backend trả202 ngay sau lưu, worker tạo đáp án và moderator thấy placeholder chưa có nội dung. Hiện submit/retry trả200 AttemptDetail có result; chưa duyệt vẫn là đáp án dự kiến, đã duyệt là chính thức riêng từng câu.

Snapshot được lưu trước AI. Chỉ READY có nội dung mới nằm trong danh sách moderator. Lỗi AI/ảnh/budget/timeout giữ bài WAITING_ANSWERS, result=null và503 {attemptId,code,message}, không tính điểm0 giả. Người dùng chủ động gửi lại cùng idempotency key hoặc retry-answers, tái sử dụng đáp án đã có. Không tự retry provider; retry chủ động cho phép FAILED/UNKNOWN thiếu nội dung. Worker không tạo đáp án, chỉ cleanup/regrade sau thay đổi đáp án. Các snapshot/báo cáo cũ là lịch sử, contract hiện hành ở [API reference](api-reference.md).

Giữ quyền ROLE_TEACHER/ROLE_MODERATOR, active PLUS, owner/version/idempotency/revision guards, placeholder nội dung/S3 key và chính sách điểm3/4/3. Không thêm collection/field/index/dependency, không chạy migration/DB thật. Thêm PROCESSING trong status hiện có, status đáp án có thể null trước khi có nội dung.

## Ranh giới và giới hạn

PracticeSubmissionService.complete có NOT_SUPPORTED, claim bài và từng đáp án atomically theo token; cùng question/version chỉ một request tạo AI, request còn lại chờ kết quả. Generation chạy Future trên executor4 luồng, queue16; provider/ảnh không nằm trong Mongo transaction. Finish dùng token để tránh ghi đè từ tác vụ cũ. AI có thể trả nhanh nếu đã có đáp án đúng phiên bản; thời gian nhanh không có nghĩa model vừa được gọi.

Giới hạn300s/request và45s/Future (bao gồm chuẩn bị ảnh/gọi AI); provider connect5s/read30s giữ nguyên. Lease đáp án60s/bài360s. BFF330s, browser360s, route maxDuration360s; các API khác20s. Proxy/hosting cần cho phép request dài tương ứng, chưa xác nhận môi trường deploy. Hủy Future không bảo đảm provider dừng xử lý/tính phí. Nếu nhiều câu cần AI vượt giới hạn request, bài giữ lại và retry dùng tiếp đáp án đã tạo.

Worker regrade vẫn giữ nhịp2s, batch tối đa20 bài/lần và nextProcessAt15s; FE vẫn poll5s tới OFFICIAL. Worker chỉ đọc dữ liệu hiện có; restart/lease hết hạn không tự gọi lại AI. Placeholder queued cũ cũng chỉ được xử lý khi có submit/retry liên quan.

## Validation

- Backend scoped format: `mvn -q "-DspotlessFiles=.*practice.*" spotless:apply` đạt.
- Backend targeted: `mvn -q "-Dtest=PracticeSubmissionServiceTest,PracticeUsecaseTest,PracticeJobsTest,PracticeRepositoryImplTest,PracticeControllerTest,PracticeExceptionHandlerTest,PracticeSchedulingConfigTest,AnswerReviewUsecaseTest,AnswerReviewControllerTest,AnswerGenerationServiceTest,PracticeRulesTest" test`: **91/91 đạt**. Lần chạy đầu phát hiện mock test còn kỳ vọng updateFirst/contract cũ và Mockito restub gọi default answer với null; đã sửa test theo behavior mới rồi chạy lại đạt.
- Backend full: `mvn -q test`: **1536 tests,1529 đạt,7 skipped,0 failures/errors**. Skipped là PaymentMongoIntegrationTest thiếu WEDU_PAYMENT_TEST_MONGO_URI; không disable/xóa test vì lỗi.
- Frontend: scoped `npx.cmd --no-install prettier --write <8 files>`, scoped `npx.cmd eslint <8 files>`, `npx.cmd tsc --noEmit --incremental false` và `npm.cmd run build` đạt.
- Harness Node tạm ngoài repo, dùng TypeScript transpile và mock boundaries: **4 nhóm đạt** — BFF giữ request/200 full detail/503 có ID và không leak field lạ; adapter timeout đúng route; service full result/timeout; hook không điều hướng khi thiếu result/lỗi và cache trước điều hướng khi đầy đủ. Không thêm test framework/dependency.
- Hoàn tất: scoped `spotless:check` + targeted tests91/91 và Prettier --check đạt; `git diff --check` đạt. Inventory35 files, links source/report, số thứ tự test và explicit types/encoding Java trong module practice đạt.

Chưa chạy browser end-to-end, AI/S3/Atlas thật hoặc đo latency thực tế; không chứng nhận chất lượng đáp án hoặc deploy proxy. Không mở rộng sang sửa client AI sinh đề, payment hay các thay đổi đang có khác trong working tree. Không commit/push.

## Files thay đổi

Inventory dưới đây chỉ tính lượt sửa submit đồng bộ, gồm25 code/test và10 docs; không liệt kê lại các file đã thay đổi từ task trước mà lượt này không sửa.

| File | Thay đổi |
| --- | --- |
| [backend/src/main/java/com/wedu/exam_creation/practice/domain/IPracticeRepository.java](<../backend/src/main/java/com/wedu/exam_creation/practice/domain/IPracticeRepository.java>) | Đổi claimAnswer theo ID; thêm claimSubmission/expireAttemptClaims; finishAttempt trả entity. |
| [backend/src/main/java/com/wedu/exam_creation/practice/domain/PracticeProcessingException.java](<../backend/src/main/java/com/wedu/exam_creation/practice/domain/PracticeProcessingException.java>) | Exception mang attemptId/code/message khi bài đã lưu nhưng xử lý chưa xong. |
| [backend/src/main/java/com/wedu/exam_creation/practice/dto/PracticeDTOs.java](<../backend/src/main/java/com/wedu/exam_creation/practice/dto/PracticeDTOs.java>) | Bỏ Submitted; thêm ProcessingError; dùng AttemptDetail cho submit/retry. |
| [backend/src/main/java/com/wedu/exam_creation/practice/controller/PracticeController.java](<../backend/src/main/java/com/wedu/exam_creation/practice/controller/PracticeController.java>) | Submit/retry trả200 kết quả đầy đủ, no-store. |
| [backend/src/main/java/com/wedu/exam_creation/practice/controller/PracticeExceptionHandler.java](<../backend/src/main/java/com/wedu/exam_creation/practice/controller/PracticeExceptionHandler.java>) | Advice riêng trả503 typed ProcessingError có mã bài đã lưu. |
| [backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImpl.java](<../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImpl.java>) | Claim/CAS đồng bộ, lọc hàng chờ có nội dung READY, placeholder không pending, retry chủ động và dọn lease. |
| [backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeSchedulingConfig.java](<../backend/src/main/java/com/wedu/exam_creation/practice/infrastructure/PracticeSchedulingConfig.java>) | Executor tạo đáp án4 luồng/queue16, shutdown khi đóng context; giữ scheduler. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionService.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionService.java>) | Lấy/tạo đáp án trong request, giới hạn thời gian, chấm và lưu kết quả; chống trùng, giữ bài khi lỗi; suspend transaction. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeUsecase.java>) | Lưu PROCESSING trước AI; submit/retry chờ service và trả detail; giữ các kiểm tra quyền/owner/version/idempotency. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeJobs.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeJobs.java>) | Bỏ scheduled generation; chỉ cleanup và chấm lại từ đáp án hiện có. |
| [backend/src/test/java/com/wedu/exam_creation/practice/controller/PracticeControllerTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/controller/PracticeControllerTest.java>) | Cập nhật response200 đầy đủ; regression503 mang attemptId và code. |
| [backend/src/test/java/com/wedu/exam_creation/practice/controller/PracticeExceptionHandlerTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/controller/PracticeExceptionHandlerTest.java>) | Kiểm tra status/body/no-store của lỗi xử lý. |
| [backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImplTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImplTest.java>) | Regression lọc moderator, claim đúng phiên bản/owner, placeholder/retry và atomic finish. |
| [backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeSchedulingConfigTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeSchedulingConfigTest.java>) | Kiểm tra giới hạn executor và scheduler có sẵn. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeUsecaseTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeUsecaseTest.java>) | Cập nhật contract đồng bộ; snapshot phải lưu trước lỗi AI; PLUS retry. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeJobsTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeJobsTest.java>) | Bỏ3 test generation do requirement đổi; giữ số004–006, kiểm regrade không tạo đáp án. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeSubmissionServiceTest.java>) | 19 ca deterministic: reuse, missing, concurrent, failure/budget/timeout/busy, manual retry, no fake score, transaction suspension. |
| [frontend/infrastructure/repositories/PracticeRepositoryImpl.ts](<../frontend/infrastructure/repositories/PracticeRepositoryImpl.ts>) | Timeout330s riêng submit/retry; giữ20s cho API khác. |
| [frontend/app/api/practice/[...path]/route.ts](<../frontend/app/api/practice/[...path]/route.ts>) | Response200 full detail, chuyển tiếp lỗi có attemptId/code, nodejs/maxDuration360. |
| [frontend/presentation/services/PracticeService.ts](<../frontend/presentation/services/PracticeService.ts>) | Submit/retry trả AttemptDetail; timeout360s. |
| [frontend/presentation/hooks/Exam/usePractice.ts](<../frontend/presentation/hooks/Exam/usePractice.ts>) | Giữ loading/locked snapshot, không auto retry, chỉ cache/điều hướng khi có result; giữ ID bài đã lưu khi lỗi. |
| [frontend/presentation/hooks/Exam/useAttemptResult.ts](<../frontend/presentation/hooks/Exam/useAttemptResult.ts>) | Retry đồng bộ và cache kết quả trả về; giữ polling chấm lại. |
| [frontend/domain/entities/practice.entity.ts](<../frontend/domain/entities/practice.entity.ts>) | Nhãn PROCESSING mô tả lấy đáp án/chấm điểm. |
| [frontend/app/(site)/exam/[examId]/practice/page.tsx](<../frontend/app/(site)/exam/[examId]/practice/page.tsx>) | Loading submit có thông báo lấy đáp án/chấm, link đến bài đã lưu khi lỗi. |
| [frontend/app/(site)/exam/attempts/[attemptId]/page.tsx](<../frontend/app/(site)/exam/attempts/[attemptId]/page.tsx>) | Cho thử hoàn tất bài PROCESSING/WAITING_ANSWERS, hiển thị loading retry. |
| [codex/development-decisions.md](<../codex/development-decisions.md>) | Ghi nhận intent đã duyệt và thay thế submit202/worker. |
| [codex/architecture.md](<../codex/architecture.md>) | Ranh giới service/executor/request/transaction và regrade. |
| [codex/business-flows.md](<../codex/business-flows.md>) | Trình tự xem trước/submit/kết quả/lỗi/retry/moderator. |
| [codex/database-schema.md](<../codex/database-schema.md>) | PROCESSING, status placeholder nullable và lease; không thêm field/index. |
| [codex/api-reference.md](<../codex/api-reference.md>) | Contract200 AttemptDetail,503 ProcessingError; không đổi path/payload. |
| [codex/module-map.md](<../codex/module-map.md>) | Call graph mới và các symbols liên quan. |
| [codex/source-catalog.md](<../codex/source-catalog.md>) | Inventory thêm/xóa/đổi symbols, liên kết đầy đủ. |
| [codex/tech-stack.md](<../codex/tech-stack.md>) | Giới hạn executor/timeout/lease và yêu cầu deployment. |
| [codex/current-status.md](<../codex/current-status.md>) | Trạng thái implementation và validation có giới hạn. |
| [codex/practice-synchronous-submit-report.md](<../codex/practice-synchronous-submit-report.md>) | Báo cáo này: thay đổi, toàn bộ files, commands/kết quả và giới hạn. |
