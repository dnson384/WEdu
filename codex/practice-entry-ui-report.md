# Đồng bộ phần làm đề tại chi tiết đề — 2026-11-30

Đã triển khai theo solution được user confirm. Trước đây PracticeEntry nằm trong card thao tác, nút xanh lá, loading/lỗi/lý do chưa đủ điều kiện là văn bản đơn giản. Hiện card làm đề riêng ở trên, nút xanh dương theo hệ thống và nút lịch sử có viền; pending có spinner, lỗi có khung đỏ và retry, điều kiện chưa đáp ứng có danh sách amber. Trên màn nhỏ sidebar cuộn bình thường, từ lg giữ sticky.

Giữ teacher guard, query key theo owner/exam, prepare request, điều kiện được làm bài và link practice/history. Chỉ khóa nút retry trong lúc đang fetch. Không đổi API/schema/backend, AI/chấm điểm, xuất/xóa đề hoặc dependency. Không thêm test framework.

## Files thuộc scope (8)

| File | Thay đổi |
| --- | --- |
| [PracticeEntry.tsx](../frontend/presentation/components/Exam/PracticeEntry.tsx) | Card, icon, buttons, loading/error/blocked states; dùng hook tách riêng. |
| [usePracticeEntry.ts](../frontend/presentation/hooks/Exam/usePracticeEntry.ts) | Mới: query/auth chuyển từ component, giữ contract và cache hiện có. |
| [exam page](<../frontend/app/(site)/exam/[examId]/page.tsx>) | Đặt PracticeEntry ngoài card thao tác; spacing và responsive sticky sidebar. |
| [development-decisions.md](development-decisions.md) | Ghi scope đã confirm. |
| [current-status.md](current-status.md) | Implementation và giới hạn kiểm tra. |
| [module-map.md](module-map.md) | Call chain component/hook/service. |
| [source-catalog.md](source-catalog.md) | Symbol hook mới và caller. |
| [practice-entry-ui-report.md](practice-entry-ui-report.md) | Báo cáo này và inventory. |

## Validation

Chạy trong frontend, đạt:

- `npx.cmd --no-install prettier --write "app/(site)/exam/[examId]/page.tsx" presentation/components/Exam/PracticeEntry.tsx presentation/hooks/Exam/usePracticeEntry.ts`
- `npx.cmd eslint "app/(site)/exam/[examId]/page.tsx" presentation/components/Exam/PracticeEntry.tsx presentation/hooks/Exam/usePracticeEntry.ts`
- `npx.cmd tsc --noEmit --incremental false`
- `npm.cmd run build` (log tại TEMP/wedu-practice-entry-build.log).
- Harness tạm `node "$env:TEMP/wedu-practice-entry-check.cjs"`: 2 nhóm, kiểm component teacher/ready links/palette/pending/blocked/error/retry và hook owner-scoped cache/guard/prepare/retry contract. Dùng React SSR và stub boundary, không gọi AI/backend thật.

Chưa kiểm tra trực tiếp browser/screenshot hoặc dịch vụ ngoài. Không chạy backend suite vì không sửa backend. Các thay đổi có sẵn ngoài scope được giữ nguyên; không stage/commit.
