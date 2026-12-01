# Loading tạo đề và tạo đáp án — 2026-11-30

## Behavior và phạm vi

Trước đây tạo đề chỉ khóa nút Tiếp tục; khi chờ đáp án trang làm đề chỉ có spinner/notice dưới cuối form và retry kết quả chỉ đổi chữ trên nút. Hiện cả3 điểm chờ dùng Loader có sẵn, không thêm component loading.

Loader giữ spinner và layout mặc định, thêm message/description tùy chọn cùng accessible status. Tạo đề báo đang tạo đề và có thể bổ sung câu bằng AI; submit/retry báo lấy/tạo đáp án còn thiếu và chấm điểm. Không hiển thị phần trăm/stage giả vì request không cung cấp tiến độ nội bộ.

Trong lúc xử lý, Loader thay form/nút/navigation liên quan, tránh thao tác cạnh tranh; guards bằng ref chặn cả nhấn nhanh trước khi React render state mới. Tạo đề giữ isSubmitting đến khi rời trang sau router.replace; response thiếu examId/errors không làm loading treo. Submit giữ isNavigating sau khi có đủ id/result, cache kết quả rồi chuyển trang; onSettled không mở guard khi đang điều hướng. Lỗi/malformed response tắt loading và cho retry. Câu trả lời vẫn bị khóa sau submit, retry dùng cùng snapshot/idempotency key.

Retry đáp án ở trang kết quả dùng handler retryAnswers có guard và chỉ cache response đúng attemptId/có result; success hết pending và hiện kết quả, failure hết pending và hiện lỗi. Không đổi route/HTTP DTO/backend/AI/timeout/Mongo/schema/điểm hoặc dependency. Không sửa AGENTS.md đang có thay đổi của người dùng. Không commit/push.

## Validation

- Scoped `npx.cmd --no-install prettier --write <7 files>` đạt trước validation.
- Scoped `npx.cmd eslint <7 files>` đạt.
- `npx.cmd tsc --noEmit --incremental false` đạt.
- `npm.cmd run build` đạt.
- Harness Node tạm ngoài repo (TypeScript transpile, mock service/hook boundaries + React SSR), **5 nhóm đạt**:
  1. Loader mặc định và message/description, status accessible.
  2. Tạo đề: chỉ một request khi nhấn lặp, chặn Back, pending đến navigation, lỗi/response rỗng mở lại retry.
  3. Submit: chặn request trùng, giữ loading qua success/navigation, lỗi giữ ID bài/snapshot/key, thiếu result giải phóng loading.
  4. Retry: một request, cache kết quả trước kết thúc pending, sai attemptId/thiếu result giải phóng loading bằng error.
  5. Render cả3 pages khi bận: dùng class spinner Loader thật và không render nút thao tác cạnh tranh.
- Scoped Prettier --check, `git diff --check`, inventory13 files/links và encoding/whitespace đạt.
- Không thêm framework/dependency/file test trong frontend. Không đổi Java nên không chạy lại backend suite.
- Chưa tương tác browser thật hoặc gọi AI/S3/Atlas; harness không thay thế kiểm screenshot/latency end-to-end.

## Files thay đổi

Tổng13 files:7 frontend và6 docs. Các thay đổi trước task được giữ nguyên.

| File | Thay đổi |
| --- | --- |
| [frontend/presentation/components/layout/Loader.tsx](<../frontend/presentation/components/layout/Loader.tsx>) | Dùng lại spinner cũ; thêm message/description optional và role=status/aria-live; default call sites tiếp tục hoạt động. |
| [frontend/presentation/hooks/Generate/Child/useMatrixDetails.ts](<../frontend/presentation/hooks/Generate/Child/useMatrixDetails.ts>) | Ref khóa request ngay khi nhấn, chặn quay lại/đổi chương; giữ loading qua navigation, giải phóng khi lỗi/response thiếu. |
| [frontend/app/(site)/generate/[draftId]/details/page.tsx](<../frontend/app/(site)/generate/[draftId]/details/page.tsx>) | Dùng Loader với thông báo tạo đề cho toàn bộ thời gian isSubmitting, không chỉ khóa nút. |
| [frontend/presentation/hooks/Exam/usePractice.ts](<../frontend/presentation/hooks/Exam/usePractice.ts>) | Guard gửi trùng đồng bộ, giữ loading qua isNavigating; lỗi/malformed response cho retry cùng snapshot/key. |
| [frontend/app/(site)/exam/[examId]/practice/page.tsx](<../frontend/app/(site)/exam/[examId]/practice/page.tsx>) | Dùng Loader thay form/tracker/nút khi chờ đáp án/điểm; bỏ notice chờ inline cũ. |
| [frontend/presentation/hooks/Exam/useAttemptResult.ts](<../frontend/presentation/hooks/Exam/useAttemptResult.ts>) | Thêm retryAnswers có guard; kiểm attemptId/result và cache trước kết thúc pending. |
| [frontend/app/(site)/exam/attempts/[attemptId]/page.tsx](<../frontend/app/(site)/exam/attempts/[attemptId]/page.tsx>) | Hiển thị Loader khi retry đáp án và gọi handler guarded thay mutate trực tiếp. |
| [codex/development-decisions.md](<../codex/development-decisions.md>) | Ghi nhận yêu cầu dùng Loader có sẵn và scope đã duyệt. |
| [codex/current-status.md](<../codex/current-status.md>) | Trạng thái implementation, validation và giới hạn. |
| [codex/module-map.md](<../codex/module-map.md>) | Liên kết Loader, pages, guards và navigation loading. |
| [codex/business-flows.md](<../codex/business-flows.md>) | Luồng chờ/thành công/lỗi/retry của tạo đề và đáp án. |
| [codex/source-catalog.md](<../codex/source-catalog.md>) | Props Loader và các symbols/handlers thay đổi. |
| [codex/ai-loading-ui-report.md](<../codex/ai-loading-ui-report.md>) | Báo cáo này: toàn bộ files, behavior, commands và giới hạn. |
