# Xác nhận bắt đầu làm bài — 2026-12-01

Được user confirm trước khi implement. Thay màn Sẵn sàng làm bài cùng phần giới thiệu/bảng điểm/nút bắt đầu bằng native dialog hỏi Bạn có muốn bắt đầu làm bài?, hai nút Không/Có. Không hoặc Escape replace về chi tiết đề; Có lưu version và mở câu hỏi/tracker như trước. Dialog tự focus Không và cleanup đóng khi unmount, hỗ trợ vòng mount/cleanup của Strict Mode.

Eligibility nằm ở hook: có data, không pending/error, reasons rỗng và chưa started. Loading/error/blocked không mở dialog. Không thay API/schema/backend/quyền, prepare, câu trả lời, idempotency, AI, submit hoặc tính điểm. Không gọi submit khi hủy. Không thêm dependency/test framework.

## Toàn bộ files trong scope (9)

| File | Thay đổi |
| --- | --- |
| [PracticeStartDialog.tsx](../frontend/presentation/components/Exam/PracticeStartDialog.tsx) | Mới: native modal Có/Không, Escape, focus và cleanup. |
| [usePractice.ts](../frontend/presentation/hooks/Exam/usePractice.ts) | Eligibility/start guard, needsStartConfirmation và cancelStart về đề. |
| [PracticePage](<../frontend/app/(site)/exam/[examId]/practice/page.tsx>) | Bỏ ready screen và imports thừa, render hộp xác nhận. |
| [development-decisions.md](development-decisions.md) | Scope user confirm. |
| [current-status.md](current-status.md) | Implementation/validation/giới hạn. |
| [module-map.md](module-map.md) | Component/hook flow. |
| [source-catalog.md](source-catalog.md) | Dialog và hook symbols. |
| [business-flows.md](business-flows.md) | Có/Không/Escape và eligibility. |
| [practice-start-confirmation-report.md](practice-start-confirmation-report.md) | Báo cáo này. |

## Validation

Đã đạt trong frontend:

- `npx.cmd --no-install prettier --write "app/(site)/exam/[examId]/practice/page.tsx" presentation/hooks/Exam/usePractice.ts presentation/components/Exam/PracticeStartDialog.tsx`
- `npx.cmd eslint "app/(site)/exam/[examId]/practice/page.tsx" presentation/hooks/Exam/usePractice.ts presentation/components/Exam/PracticeStartDialog.tsx`
- `npx.cmd tsc --noEmit --incremental false`
- `node "$env:TEMP/wedu-practice-start-check.cjs"`: 3 nhóm, stub React lifecycle/dialog và external boundary; kiểm showModal/focus/cleanup/remount, nút Có/Không/Escape, guard loading/error/blocked, hủy về đúng exam, start/version/submit snapshot, page dialog/started/loading/error. Không gọi API thật.

`npm.cmd run build` đạt (log TEMP/wedu-practice-start-build.log). `git -c core.safecrlf=false diff --check` đạt.

Chưa browser/screenshot hoặc AI/backend thật. Không chạy backend suite vì không sửa Java. Giữ các thay đổi có sẵn ngoài scope, không stage/commit.
