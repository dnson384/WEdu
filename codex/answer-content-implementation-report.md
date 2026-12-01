# Nội dung đáp án theo template và variables — 2026-11-29

> Cập nhật link source 2026-11-30 sau khi chuyển sinh đáp án sang module AI. Nội dung/commands/validation bên dưới là snapshot lịch sử; [ranh giới hiện hành](ai-answer-module-refactor-report.md).

## Behavior và contract

Trước đây Answer.explanation là chuỗi, render thuần và sửa bằng textarea. Hiện Answer.content dùng cùng ContentDTO/VariablesDTO của câu hỏi:

```json
{
  "choice": 0,
  "content": {
    "template": "Áp dụng <math_0>, xem <img_0>.",
    "variables": {
      "math": { "math_0": "F=ma" },
      "image": { "img_0": "media/answers/example.png" }
    }
  }
}
```

choice/statements/accepted/numericValue/tolerance/unit tiếp tục là dữ liệu chấm điểm, không thay cách tính3/4/3. AI bắt buộc trả content và chỉ tái sử dụng ảnh từ snapshot câu hỏi/phương án; không tự sinh ảnh/key/URL mới. Template tối đa50000, mỗi LaTeX10000, variables khớp tham chiếu <math_N>/<img_N>. Renderer dùng ReferencedContent/KaTeX hiện có (trust=false); moderator dùng QuestionContentEditor, có công thức/ảnh/xem trước.

Legacy explanation vẫn được đọc và bọc thành template thuần khi trả DTO/hiển thị; không tự tách LaTeX trong chuỗi cũ, không gọi lại AI hoặc backfill dữ liệu thật. Nếu content mới có nhưng sai thì bị từ chối, không dùng explanation cũ để bỏ qua validation. Record giữ constructor7 tham số để tương thích call sites cũ; content là tham số8.

QuestionAnswers.answer và ExamAttempts.result/history nhúng thêm content. Trong DB ảnh là S3 key; DTO ký URL trên bản sao, giữ revision/signature và dữ liệu gốc. Không xóa ảnh cũ vì snapshot/history có thể đang dùng. Không thêm collection/index/dependency/config hoặc migration.

PATCH /moderator/question-answers/{answerId} giữ JSON {revision,answer}; thêm multipart/form-data cùng path, part payload application/json và ảnh đặt tên content.img_N. BFF /api/practice forward multipart; Axios tự đặt boundary. Tối đa10 ảnh JPEG/PNG ≤5 MiB/ảnh, MIME thật do S3Service/Tika kiểm. Backend giữ ảnh cũ theo tham chiếu trong bản lưu; key/URL tùy ý do client gửi không được dùng để gán ảnh mới. 204 thành công,400 invalid,403 quyền,404 not-found,409 revision/trạng thái. Quyền/PLUS/owner/submit đồng bộ/regrade giữ nguyên.

Upload diễn ra trước CAS; precheck revision/trạng thái ngăn tải ảnh cho bản đã cũ/đã duyệt/đang AI. Validation/upload thất bại hoặc CAS conflict dọn ảnh mới đã tạo. Lỗi ghi Mongo không rõ kết quả giữ ảnh vì DB có thể đã ghi thành công; có thể còn object chưa được tham chiếu, không thêm job tự xóa trong scope này.

## Validation

- Java: scoped `mvn -q "-DspotlessFiles=.*practice.*" spotless:apply` và `spotless:check` đạt.
- Targeted: `mvn -q "-Dtest=AnswerContentServiceTest,AnswerGenerationServiceTest,AnswerReviewUsecaseTest,AnswerReviewControllerTest,PracticeUsecaseTest,PracticeRulesTest,PracticeRepositoryImplTest,PracticeSubmissionServiceTest" test`. **104/104 đạt** trên snapshot cuối, cùng scoped Spotless check. Một lần chạy đầu có test role multipart dùng payload thiếu revision nên bị400 trước method security; đã sửa fixture hợp lệ để kiểm403, không làm yếu validation/quyền production.
- Full backend: `mvn -q test` đạt **1563 tests:1556 pass,7 skipped,0 failures/errors**; skipped là PaymentMongoIntegrationTest do không có WEDU_PAYMENT_TEST_MONGO_URI. Không disable hoặc xóa test vì lỗi.
- Frontend scoped Prettier --write, ESLint trên11 files, `npx.cmd tsc --noEmit --incremental false` và `npm.cmd run build` đạt; scoped Prettier --check cuối cùng đạt.
- Harness Node tạm ngoài repo (mock boundary, không thêm framework/dependency) đạt4 nhóm: renderer công thức/ảnh/legacy; editor số + rich multipart + khóa khi lưu + revoke preview; editor câu hỏi cũ giữ payload/công thức sau khi dùng hook chung; BFF forward payload/file multipart nguyên vẹn.
- `git diff --check`, inventory/links35 files, test naming/numbering/DisplayName và explicit types/encoding trong các file Java thay đổi đạt.
- Chưa chạy browser end-to-end hoặc gọi AI/S3/Atlas thật; các test chỉ mock/stub external boundaries. Không chứng nhận chất lượng lời giải hay latency thực tế. Cleanup object khi Mongo ghi không rõ kết quả chỉ được xử lý bảo thủ như trên.

## Files thay đổi

35 files trong lượt này:7 production Java,7 test Java,11 frontend,10 docs. Những thay đổi từ task trước được giữ nguyên; inventory không lặp lại file của task trước không sửa trong lượt này. Không commit/push.

| File | Thay đổi |
| --- | --- |
| [backend/src/main/java/com/wedu/exam_creation/practice/domain/PracticeModels.java](<../backend/src/main/java/com/wedu/exam_creation/practice/domain/PracticeModels.java>) | Answer thêm ContentDTO content; constructor7 tham số tương thích dữ liệu/test legacy. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/AnswerContentService.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/AnswerContentService.java>) | Service mới: validate tham chiếu/variables, fallback legacy, ký URL trên bản sao, chuẩn bị và dọn ảnh sửa. |
| [backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationService.java](<../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationService.java>) | Prompt bắt buộc content; không nhận explanation-only; ảnh đầu ra chỉ được thuộc snapshot đầu vào. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeRules.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeRules.java>) | Validate content mới hoặc explanation legacy; giữ quy tắc tính điểm. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/PracticeUsecase.java>) | Inject content service; chuyển content ở đáp án trong result/history khi trả DTO, không sửa snapshot gốc. |
| [backend/src/main/java/com/wedu/exam_creation/practice/usecase/AnswerReviewUsecase.java](<../backend/src/main/java/com/wedu/exam_creation/practice/usecase/AnswerReviewUsecase.java>) | Detail dùng đáp án đã ký URL; edit JSON/multipart, revision precheck/CAS và cleanup an toàn. |
| [backend/src/main/java/com/wedu/exam_creation/practice/controller/AnswerReviewController.java](<../backend/src/main/java/com/wedu/exam_creation/practice/controller/AnswerReviewController.java>) | Thêm editWithImages cùng PATCH path theo consumes multipart; giữ JSON edit. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/AnswerContentServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/AnswerContentServiceTest.java>) | 15 test cho legacy, template/variables, key ảnh, display không mutate, upload/cleanup, lỗi và giới hạn file. |
| [backend/src/test/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationServiceTest.java](<../backend/src/test/java/com/wedu/exam_creation/ai/usecase/AIAnswerGenerationServiceTest.java>) | Cập nhật AI response fixture theo content; thêm từ chối provider legacy và key ảnh ngoài câu hỏi. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeRulesTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeRulesTest.java>) | Chấm điểm và snapshot rich content; không fallback legacy để bỏ qua content mới sai. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeUsecaseTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/PracticeUsecaseTest.java>) | Mock dependency mới; kiểm chuyển đáp án ở cả result/history và giữ dữ liệu gốc. |
| [backend/src/test/java/com/wedu/exam_creation/practice/usecase/AnswerReviewUsecaseTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/usecase/AnswerReviewUsecaseTest.java>) | Mock contents; kiểm conflict/approved, cleanup khi CAS thất bại và giữ ảnh khi Mongo chưa rõ kết quả ghi. |
| [backend/src/test/java/com/wedu/exam_creation/practice/controller/AnswerReviewControllerTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/controller/AnswerReviewControllerTest.java>) | Multipart thành công, role bị chặn, JSON tương thích và thiếu payload400. |
| [backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImplTest.java](<../backend/src/test/java/com/wedu/exam_creation/practice/infrastructure/PracticeRepositoryImplTest.java>) | BSON roundtrip có cả content công thức/ảnh và đáp án legacy. |
| [frontend/domain/entities/practice.entity.ts](<../frontend/domain/entities/practice.entity.ts>) | QuestionAnswer thêm content, explanation optional/nullable legacy. |
| [frontend/presentation/utils/answerContent.ts](<../frontend/presentation/utils/answerContent.ts>) | Helper chung lấy content hoặc bọc explanation cũ thành template thuần. |
| [frontend/presentation/hooks/Moderator/useQuestionContentEditor.ts](<../frontend/presentation/hooks/Moderator/useQuestionContentEditor.ts>) | Hook mới dùng chung quản lý nội dung, tham chiếu, chọn ảnh và lifecycle preview URL. |
| [frontend/presentation/hooks/Moderator/usePendingQuestionEdit.ts](<../frontend/presentation/hooks/Moderator/usePendingQuestionEdit.ts>) | Dùng hook nội dung chung, giữ payload/validation/saving của chỉnh sửa câu hỏi. |
| [frontend/presentation/hooks/Moderator/useAnswerEditor.ts](<../frontend/presentation/hooks/Moderator/useAnswerEditor.ts>) | Dùng content draft chung; validate và tạo multipart payload/ảnh cùng revision; giữ metadata chấm. |
| [frontend/presentation/hooks/Moderator/useAnswerReview.ts](<../frontend/presentation/hooks/Moderator/useAnswerReview.ts>) | Save nhận FormData, chuyển tới service; review flow không đổi. |
| [frontend/presentation/components/Exam/AnswerView.tsx](<../frontend/presentation/components/Exam/AnswerView.tsx>) | Render nội dung bằng ReferencedContent hỗ trợ công thức/ảnh và fallback legacy. |
| [frontend/presentation/components/Exam/AnswerEditor.tsx](<../frontend/presentation/components/Exam/AnswerEditor.tsx>) | Thay textarea lời giải bằng QuestionContentEditor có preview; save FormData. |
| [frontend/presentation/components/Moderator/AnswerReviewCard.tsx](<../frontend/presentation/components/Moderator/AnswerReviewCard.tsx>) | Đồng bộ type callback lưu FormData. |
| [frontend/presentation/services/PracticeService.ts](<../frontend/presentation/services/PracticeService.ts>) | edit nhận và gửi FormData, revision nằm trong payload. |
| [frontend/app/api/practice/[...path]/route.ts](<../frontend/app/api/practice/[...path]/route.ts>) | Forward multipart cho PATCH moderator, giữ allowlist/error/no-store và JSON route khác. |
| [codex/development-decisions.md](<../codex/development-decisions.md>) | Ghi nhận scope content và tương thích legacy đã được duyệt. |
| [codex/architecture.md](<../codex/architecture.md>) | Ranh giới content service, DTO, ảnh và editor/hook dùng chung. |
| [codex/business-flows.md](<../codex/business-flows.md>) | Tạo/hiển thị/sửa/duyệt lời giải có công thức/ảnh và cleanup. |
| [codex/database-schema.md](<../codex/database-schema.md>) | Answer.content nhúng trong đáp án và snapshot/history, giữ explanation legacy. |
| [codex/api-reference.md](<../codex/api-reference.md>) | Contract content và multipart PATCH, validation/response/giới hạn. |
| [codex/module-map.md](<../codex/module-map.md>) | Call graph/symbols content service và luồng multipart. |
| [codex/source-catalog.md](<../codex/source-catalog.md>) | Inventory thêm/đổi symbols và links nguồn. |
| [codex/tech-stack.md](<../codex/tech-stack.md>) | Không thêm dependency; renderer/KaTeX/Tika/FormData/S3 và giới hạn. |
| [codex/current-status.md](<../codex/current-status.md>) | Implementation và kết quả validation có giới hạn. |
| [codex/answer-content-implementation-report.md](<../codex/answer-content-implementation-report.md>) | Báo cáo này: toàn bộ files, behavior/contract, kiểm tra và giới hạn. |
