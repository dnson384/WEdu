# Xác nhận ngay trên trang xem trước — 2026-12-01

Triển khai theo user confirm. Trước: nhấn Làm đề đổi sang practice trước khi mở dialog. Sau: nút tại preview mở modal native trên top layer, nền tối và blur; Không/Escape chỉ đóng modal, không navigation, không đổi scroll. Có điều hướng practice một lần và mở ngay câu hỏi/tracker.

Hook entry quản lý modal/navigation, component chỉ render. Xác nhận chuyển tiếp bằng marker QueryClient tạm theo owner/exam; usePractice đọc khi khởi tạo started/version và xóa marker sau mount. Cả hai initializer của Strict Mode đọc cùng marker trước effect, không consume trong render. Marker không lưu vào URL/storage/database và không thay quyền/backend guards. Có data hợp lệ, không pending/error/reasons mới khởi tạo started; direct URL/reload không marker vẫn dùng dialog fallback hiện có. Trang practice không cần sửa JSX.

Không đổi API/schema/backend, câu trả lời, submit/idempotency, AI/chấm hoặc dependencies. Các thay đổi có sẵn ngoài scope được giữ nguyên; không stage/commit.

## Files thuộc scope (10)

| File | Thay đổi |
| --- | --- |
| [PracticeEntry.tsx](../frontend/presentation/components/Exam/PracticeEntry.tsx) | Nút mở modal ở preview và render dialog; giữ history link. |
| [usePracticeEntry.ts](../frontend/presentation/hooks/Exam/usePracticeEntry.ts) | State/handlers mở/hủy/xác nhận, guard điều hướng lặp và marker owner/exam. |
| [PracticeStartDialog.tsx](../frontend/presentation/components/Exam/PracticeStartDialog.tsx) | Backdrop blur bổ sung trên nền tối; native top-layer/focus/Escape giữ nguyên. |
| [usePractice.ts](../frontend/presentation/hooks/Exam/usePractice.ts) | Khởi tạo started/version với marker hợp lệ, xóa marker sau mount; fallback trực tiếp giữ nguyên. |
| [development-decisions.md](development-decisions.md) | Quyết định mới về vị trí xác nhận. |
| [current-status.md](current-status.md) | Implementation, kết quả và giới hạn. |
| [module-map.md](module-map.md) | Hook/modal/marker call chain. |
| [source-catalog.md](source-catalog.md) | Các symbol mới/đổi. |
| [business-flows.md](business-flows.md) | Preview cancel/confirm và direct URL fallback. |
| [practice-preview-confirmation-report.md](practice-preview-confirmation-report.md) | Báo cáo này. |

## Validation

Tại frontend, đạt:

- `npx.cmd --no-install prettier --write presentation/hooks/Exam/usePracticeEntry.ts presentation/components/Exam/PracticeEntry.tsx presentation/components/Exam/PracticeStartDialog.tsx presentation/hooks/Exam/usePractice.ts`
- `npx.cmd eslint presentation/hooks/Exam/usePracticeEntry.ts presentation/components/Exam/PracticeEntry.tsx presentation/components/Exam/PracticeStartDialog.tsx presentation/hooks/Exam/usePractice.ts`
- `npx.cmd tsc --noEmit --incremental false`
- `npm.cmd run build` (log TEMP/wedu-practice-preview-confirm-build.log).
- `node "$env:TEMP/wedu-practice-preview-confirm-check.cjs"`: 4 nhóm dialog lifecycle/buttons/Escape, practice guards/version/submit, page fallback/states và preview+hành vi chuyển tiếp. Bao phủ hủy không route, Có route một lần, marker đúng owner/exam bị xóa và không hỏi lại, direct entry vẫn hỏi, error/blocked không bắt đầu. Mock/stub boundary, không gọi API thật. Lần đầu script có assertion async đọc fixture đã reset; sửa thứ tự assertion trong script tạm rồi đạt, không sửa production để pass.
- `git -c core.safecrlf=false diff --check`.

Chưa kiểm trực tiếp browser/screenshot, scroll/blur thực tế hoặc dịch vụ thật. Không chạy backend suite vì không sửa Java; không thêm test framework.
