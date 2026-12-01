# Trang xem điểm/đáp án và tracking kết quả — 2026-11-30

## Behavior

Trước đây kết quả là danh sách câu phẳng, card điểm/lời giải đơn giản và không có tracker. Hiện tổng điểm, thời điểm nộp, badge trạng thái, refresh/làm lại/lịch sử/retry đồng bộ card trắng/nền xanh nhạt/nút hệ thống. Nội dung và tracker hai cột từ xl, màn nhỏ tracker ở trên. Câu nhóm theo heading Phần N. Loại với số câu toàn đề và anchor ID giữ nguyên.

Mỗi câu dùng card readonly: trạng thái đúng/sai, điểm đạt/tối đa, câu trả lời đã chọn bị khóa và đáp án/lời giải. AnswerView tiếp tục render template/variables công thức/ảnh/legacy. Dự kiến/chính thức theo score.official được hiển thị độc lập màu đúng/sai.

Tracker chỉ có số câu, không dấu tích, màu:
- earned=0: sai, đỏ (bao gồm bỏ trống đã chấm0).
- 0<earned<maximum: sai một phần, vàng.
- earned đạt maximum: đúng, xanh lá; dùng sai số máy tương đối8×Number.EPSILON khi so sánh để tránh phân loại nhầm do biểu diễn số.
- Không score hoặc score không hợp lệ: chưa chấm, xám. Không tự gán0 khi chưa có đáp án.

Phân loại dựa raw score backend trước format tối đa3 chữ số thập phân, không tự đối chiếu đáp án hoặc tính lại điểm. Summary/counters dựng lại theo query.data nên polling cập nhật cả màu. Giữ polling5s tới OFFICIAL, Loader khi retry, retry guard/cache/validation, nút retry theo PLUS như trước và lịch sử cập nhật điểm. Không đổi API/DTO backend/schema/Java/AI/quyền/chấm điểm.

## Dùng lại implementation

QuestionTrackerGrid nhận items/state styles/legend/activeId/onNavigate để dùng cho cả PracticeQuestionTracker và AttemptResultTracker. Tracking làm đề giữ màu cũ và không dấu tích. useQuestionNavigation tách logic scroll/resize+rAF/focus/anchor/reduced motion/cleanup hiện có; usePracticeProgress và useAttemptResult cùng dùng, không copy viewport logic. resultPresentation giữ palette/labels dùng chung cho card/tracker; logic phân loại/tổng hợp nằm ở util, page tập trung render.

## Validation

- Scoped `npx.cmd --no-install prettier --write <10 files>` đạt trước validation.
- Scoped `npx.cmd eslint <10 files>` đạt (chạy lại sau điều chỉnh sai số máy).
- `npx.cmd tsc --noEmit --incremental false` đạt.
- `npm.cmd run build` đạt.
- Harness tạm ngoài repo, mock boundaries/viewport + React SSR, **6 nhóm đạt**:
  1. Phân loại/missing/zero/floating point/điểm rất nhỏ, grouping/counters và không mutate input.
  2. Grid màu đỏ/vàng/xanh lá/xám, click/active, không icon và giữ màu tracker làm đề.
  3. Card response disabled, công thức, nhãn official/provisional, chưa chấm.
  4. Viewport scroll/focus/reduced-motion/cleanup dùng chung.
  5. Query data mới đổi màu/counts, OFFICIAL dừng polling, retry chỉ một request/cache/error release.
  6. Trang render headings/anchors, dự kiến, chưa chấm/PLUS button guard, Loader và lỗi tải.
- Scoped Prettier --check, `git diff --check`, inventory16 files/links và encoding/whitespace đạt.
- Không thêm framework/dependency/file test frontend. Không đổi Java nên không chạy backend suite.
- Chưa browser thật/screenshot hoặc AI/S3/Atlas; SSR không chứng nhận click/layout end-to-end.
- Không commit/push; các thay đổi trước task được giữ nguyên.

## Files thay đổi

Tổng16 files:10 frontend (6 mới,4 sửa) và6 docs.

| File | Thay đổi |
| --- | --- |
| [frontend/app/(site)/exam/attempts/[attemptId]/page.tsx](<../frontend/app/(site)/exam/attempts/[attemptId]/page.tsx>) | Đồng bộ tổng điểm/metadata/actions/error/history, layout rộng và sections câu hỏi; nối tracker/card và giữ Loader/retry. |
| [frontend/presentation/hooks/Exam/useAttemptResult.ts](<../frontend/presentation/hooks/Exam/useAttemptResult.ts>) | Memoize summary từ query data và nối navigation chung, giữ query/polling/retry/guard/cache. |
| [frontend/presentation/hooks/Exam/usePracticeProgress.ts](<../frontend/presentation/hooks/Exam/usePracticeProgress.ts>) | Delegate viewport/focus/scroll cho hook chung, giữ progress/sections và contract trả về. |
| [frontend/presentation/hooks/Exam/useQuestionNavigation.ts](<../frontend/presentation/hooks/Exam/useQuestionNavigation.ts>) | Mới: tách logic viewport/rAF/reduced-motion/cleanup dùng chung từ usePracticeProgress. |
| [frontend/presentation/components/Exam/PracticeQuestionTracker.tsx](<../frontend/presentation/components/Exam/PracticeQuestionTracker.tsx>) | Dùng QuestionTrackerGrid, giữ progress/counts/palette và không dấu tích của trang làm đề. |
| [frontend/presentation/components/Exam/QuestionTrackerGrid.tsx](<../frontend/presentation/components/Exam/QuestionTrackerGrid.tsx>) | Mới: grid/legend generic cho state metadata và điều hướng/active question dùng chung. |
| [frontend/presentation/components/Exam/AttemptResultTracker.tsx](<../frontend/presentation/components/Exam/AttemptResultTracker.tsx>) | Mới: count đúng/sai một phần/sai/chưa chấm và lưới số câu màu tương ứng. |
| [frontend/presentation/components/Exam/AttemptResultQuestion.tsx](<../frontend/presentation/components/Exam/AttemptResultQuestion.tsx>) | Mới: card kết quả readonly, điểm, state badge, nhãn đáp án dự kiến/chính thức và lời giải. |
| [frontend/presentation/components/Exam/resultPresentation.ts](<../frontend/presentation/components/Exam/resultPresentation.ts>) | Mới: palette/labels và thứ tự legend chung cho card/tracker. |
| [frontend/presentation/utils/attemptResult.ts](<../frontend/presentation/utils/attemptResult.ts>) | Mới: phân loại earned/maximum, map response/score/sections, tổng count và format điểm. |
| [codex/development-decisions.md](<../codex/development-decisions.md>) | Ghi scope màu và đồng bộ UI đã confirm. |
| [codex/current-status.md](<../codex/current-status.md>) | Implementation và validation có giới hạn. |
| [codex/module-map.md](<../codex/module-map.md>) | Call graph trang kết quả và grid/navigation dùng chung. |
| [codex/source-catalog.md](<../codex/source-catalog.md>) | Inventory symbols/types mới và contract hook thay đổi. |
| [codex/business-flows.md](<../codex/business-flows.md>) | Phân loại điểm, trạng thái chưa chấm/dự kiến/chính thức, polling và navigation. |
| [codex/attempt-result-ui-report.md](<../codex/attempt-result-ui-report.md>) | Báo cáo này: toàn bộ files, behavior, commands và giới hạn. |
