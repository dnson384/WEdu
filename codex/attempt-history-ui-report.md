# Đồng bộ giao diện lịch sử làm đề — 2026-11-30

Triển khai theo solution user confirm. Trước: shell mặc định nền slate, card đơn giản gộp ngày/trạng thái/điểm một dòng, loading/error/empty và pagination là text/nút chưa đồng bộ. Sau: shell wide nền blue-50/50 như trang kết quả, tổng số bài nộp, card riêng metadata/badge/score/nút Xem kết quả, layout responsive và title break-words.

Điểm 0 vẫn hiển thị 0/10, số lẻ dùng formatter vi-VN hiện có; null hiển thị Chưa có điểm. Badge OFFICIAL xanh lá, PROVISIONAL amber, trạng thái khác gray; không suy trạng thái từ điểm. Filter examId và link kết quả giữ nguyên; back link về đề tương ứng khi có filter. Pending có spinner/status, error có alert/retry, empty có hướng dẫn. Pagination hiển thị trang hiện tại/tổng, logic ở hook theo pageSize response (fallback20), khóa thao tác khi fetching và chặn vượt giới hạn.

Không đổi backend/API/schema, quyền, query key theo owner/exam/page, dữ liệu lịch sử hoặc chấm điểm. Không thêm dependency/framework. Giữ các thay đổi có sẵn ngoài scope; không stage/commit.

## Files thuộc scope (8)

| File | Thay đổi |
| --- | --- |
| [HistoryPage](<../frontend/app/(site)/exam/attempts/page.tsx>) | Shell wide, summary, states, filtered back link và navigation phân trang. |
| [AttemptHistoryCard.tsx](../frontend/presentation/components/Exam/AttemptHistoryCard.tsx) | Mới: card bài nộp với metadata/score/status/result link. |
| [useAttemptHistory.ts](../frontend/presentation/hooks/Exam/useAttemptHistory.ts) | Tính totalPages và handlers/guards phân trang; giữ fetch contract. |
| [development-decisions.md](development-decisions.md) | Scope đã được confirm. |
| [current-status.md](current-status.md) | Implementation và validation/giới hạn. |
| [module-map.md](module-map.md) | Call chain và hook interface. |
| [source-catalog.md](source-catalog.md) | Card symbol và caller/hook. |
| [attempt-history-ui-report.md](attempt-history-ui-report.md) | Báo cáo/inventory này. |

## Validation

Đạt, chạy tại frontend:

- `npx.cmd --no-install prettier --write "app/(site)/exam/attempts/page.tsx" presentation/components/Exam/AttemptHistoryCard.tsx presentation/hooks/Exam/useAttemptHistory.ts`
- `npx.cmd eslint "app/(site)/exam/attempts/page.tsx" presentation/components/Exam/AttemptHistoryCard.tsx presentation/hooks/Exam/useAttemptHistory.ts`
- `npx.cmd tsc --noEmit --incremental false`
- `npm.cmd run build` (log TEMP/wedu-attempt-history-build.log).
- `node "$env:TEMP/wedu-attempt-history-check.cjs"`: 3 nhóm card/page/hook (SSR và stub boundary); bao phủ điểm0/lẻ/null, official/provisional/processing, title dài/result link, pending/error/retry/empty/data, filter/back link, pagination bounds/fetch guard/pageSize và owner query/service contract. Lần đầu harness lỗi resolver relative import; sửa resolver của script tạm rồi cả3 nhóm đạt, không sửa production để pass.
- `git -c core.safecrlf=false diff --check`.

Không thêm frontend test framework. Chưa kiểm trực tiếp browser/screenshot hoặc API/AI thật; không chạy backend suite vì không sửa backend. Không có lỗi validation production trong lượt này.
