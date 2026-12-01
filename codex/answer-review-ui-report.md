# Đồng bộ giao diện duyệt đáp án — 2026-11-29

## Trước và sau

Trước: trang /moderator/answers lồng PracticeShell vào ModeratorLayout, tạo navbar/main thứ hai, cộng margin và có link Danh sách đề của teacher. Form sửa luôn mở trong mọi card, trạng thái và phân trang đơn giản, không đồng bộ trang kiểm duyệt câu hỏi/tệp tin.

Sau: chỉ dùng ModeratorLayout cha. Nội dung max-w-6xl, header Không gian kiểm duyệt, mô tả và nút Làm mới; card trắng bo góc viền gray-200, badge trạng thái/loại câu, phần câu hỏi/đáp án/lời giải và footer nút xanh theo trang kiểm duyệt câu hỏi. Form mở khi bấm Chỉnh sửa, có Lưu/Hủy; khóa các action duyệt/cần xử lý khi đang sửa để tránh duyệt nhầm bản chưa lưu. Refresh và phân trang khóa khi đang fetch/mutation; tự quay lại trang hợp lệ sau khi duyệt hết trang cuối. Notice thành công và các trạng thái tải/rỗng/lỗi trình bày đồng bộ.

Không đổi backend, API/schema, quyền, revision hoặc validation đáp án. Không thêm search/filter giả lập. Render câu hỏi/công thức/ảnh và đáp án dùng lại components hiện có. PracticeQuestion embedded chỉ đổi wrapper khi truyền prop; mặc định giữ style cũ của trang teacher. Các thay đổi task trước được giữ nguyên, không commit/push.

## File thay đổi trong task

| File | Thay đổi |
| --- | --- |
| [answers/page.tsx](<../frontend/app/(site)/moderator/answers/page.tsx>) | Bỏ shell lồng, header/list/loading/empty/error/notice/phân trang moderator. |
| [AnswerReviewCard.tsx](../frontend/presentation/components/Moderator/AnswerReviewCard.tsx) | Card reusable, badges, nội dung, toggle editor và footer actions có trạng thái xử lý. |
| [AnswerEditor.tsx](../frontend/presentation/components/Exam/AnswerEditor.tsx) | Style controls/nút/lỗi đồng bộ, thêm Hủy và phân biệt đang lưu với khóa thao tác chung. |
| [PracticeQuestion.tsx](../frontend/presentation/components/Exam/PracticeQuestion.tsx) | Thêm embedded để render trong card không lặp khung/type; mặc định giữ nguyên. |
| [useAnswerReview.ts](../frontend/presentation/hooks/Moderator/useAnswerReview.ts) | Notice, handler save/review/refresh và điều chỉnh trang cuối khi hàng chờ giảm. |
| [current-status.md](current-status.md) | Trạng thái source và kiểm tra/giới hạn. |
| [module-map.md](module-map.md) | Quan hệ layout/page/card/editor/hook. |
| [source-catalog.md](source-catalog.md) | Symbols/props mới. |
| [answer-review-ui-report.md](answer-review-ui-report.md) | Báo cáo và inventory task. |

## Validation

- `npx.cmd --no-install prettier --write "app/(site)/moderator/answers/page.tsx" presentation/components/Moderator/AnswerReviewCard.tsx presentation/components/Exam/AnswerEditor.tsx presentation/components/Exam/PracticeQuestion.tsx presentation/hooks/Moderator/useAnswerReview.ts` — đạt.
- `npx.cmd --no-install eslint "app/(site)/moderator/answers/page.tsx" presentation/components/Moderator/AnswerReviewCard.tsx presentation/components/Exam/AnswerEditor.tsx presentation/components/Exam/PracticeQuestion.tsx presentation/hooks/Moderator/useAnswerReview.ts` — đạt, không lỗi/cảnh báo.
- `npx.cmd --no-install tsc --noEmit --incremental false` — đạt.
- `npm.cmd run build` — đạt ngoài sandbox.
- Harness tạm Node/TypeScript + React renderToStaticMarkup (Navbar/auth/query mock, không thêm framework/dependency/file test trong repo): chỉ một navbar/main/margin/h1, không link teacher, editor mặc định đóng, nút READY/QUEUED/RUNNING, loading/empty/error/success và editor cả ba loại — đạt.
- Harness hook với service/query/mutation mock: giữ payload/revision khi save/approve, refetch và quay khỏi trang cuối rỗng, cập nhật notice — đạt. Không gọi API thật.
- `git diff --check` và links inventory — đạt.
- Không có browser kết nối trong inventory; chưa kiểm screenshot responsive hoặc click tương tác trên browser thật. Harness render chỉ kiểm markup và các nhánh với mock, không chứng nhận layout pixel. Không chạy backend tests vì backend/contract không đổi.
