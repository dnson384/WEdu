# Giao diện làm đề và tracking câu hỏi — 2026-11-29

## Behavior trước và sau

Trước đây trang làm đề dùng layout đơn giản, chỉ có bộ đếm (đúng/sai mới chọn một phần cũng tính đã trả lời), nhiều lựa chọn phải nhấn radio và đúng/sai dùng dropdown. Hiện trang dùng nền xanh nhạt, card trắng bo góc/nút xanh theo các trang đề thi, intro/loading/error/eligibility đồng bộ. Bố cục hai cột từ xl: nội dung và tracker sticky; màn nhỏ tracker ở trên và danh sách số câu có vùng cuộn.

Tracker có tiến độ hoàn thành, số câu chưa làm/làm một phần, nhóm số câu theo loại. Ô số câu mang trạng thái chưa làm/làm một phần/hoàn thành và viền đang xem; nhấn để cuộn/focus đến câu tương ứng. Cuộn trang tự cập nhật câu đang xem; rAF giới hạn cập nhật scroll/resize và cleanup khi unmount. Cuộn tôn trọng prefers-reduced-motion.

Nhiều lựa chọn dùng label chứa native radio cùng toàn bộ chữ/công thức/ảnh, chọn cả nội dung được; có màu/viền khi chọn, focus và disabled. Đúng/sai dùng cùng component cho hai lựa chọn Đúng/Sai, mỗi mệnh đề có group riêng, không tự chọn mặc định. Đổi một mệnh đề giữ các giá trị khác, bao gồm false. Fieldset/radio và callback đều giữ guard disabled. Trả lời ngắn giữ maxLength1000 và đơn vị.

Tiến độ: choice0 hợp lệ vẫn hoàn thành; text cần trim khác rỗng; đúng/sai chỉ hoàn thành khi toàn bộ mệnh đề có boolean, một phần được chọn là partial, chưa chọn là unanswered. Tracker không đoán điểm/đáp án và không lưu dữ liệu mới.

## Phạm vi và tương thích

Tám files frontend và sáu docs. Không đổi API/schema/Java/quyền/PLUS/quy tắc chấm, không thêm dependency/test framework/timer/lưu nháp. usePractice chỉ tích hợp progress, giữ snapshot/idempotency, loading đến khi có điểm, khóa sau submit, link bài đã lưu và retry cùng bài. PracticeShell có props tùy chọn cho layout rộng; các trang lịch sử/kết quả giữ layout mặc định. Nhánh PracticeQuestion không onChange vẫn read-only cho moderator/kết quả.

Không sửa các thay đổi có sẵn khác, không commit/push.

## Validation

- Scoped `npx.cmd --no-install prettier --write <8 files>`: đạt, trước validation.
- Scoped `npx.cmd eslint <8 files>`: đạt.
- `npx.cmd tsc --noEmit --incremental false`: đạt.
- `npm.cmd run build`: đạt.
- Harness Node tạm ngoài repo, TypeScript transpile + React SSR/callback và mock viewport, **6 nhóm đạt**:
  1. Progress: choice0, false, đúng/sai partial/complete, whitespace, index sai và đề rỗng.
  2. MC: label chứa radio/nội dung/KaTeX/ảnh, callback chọn đúng index.
  3. TF: radio group độc lập, chưa chọn mặc định, giữ false, không select; disabled không đổi response, read-only không sinh controls.
  4. Tracker: đủ nút điều hướng, aria-current, aria-valuenow và trạng thái completion.
  5. Viewport: cập nhật theo scroll, focus/scrollIntoView, reduced motion, anchor thiếu và cleanup event/frame.
  6. Render trang: bắt đầu, câu hỏi/tracker, loading chấm bài và trạng thái retry vẫn khóa inputs.
- Scoped Prettier --check, `git diff --check`, inventory14 files, links docs/source, encoding/whitespace: đạt.
- Không đổi Java nên không chạy lại backend suite.
- Chưa chạy browser thật/screenshot; harness kiểm cấu trúc native label và callback, không thay thế kiểm thử click/layout ở trình duyệt thật. Không gọi AI/S3/Atlas.

## Files thay đổi

| File | Thay đổi |
| --- | --- |
| [frontend/app/(site)/exam/[examId]/practice/page.tsx](<../frontend/app/(site)/exam/[examId]/practice/page.tsx>) | Đồng bộ intro/loading/error/eligibility/nộp bài, bố cục responsive với tracker và anchor câu hỏi. |
| [frontend/presentation/components/Exam/PracticeQuestion.tsx](<../frontend/presentation/components/Exam/PracticeQuestion.tsx>) | Nhiều lựa chọn dùng ô radio toàn nội dung; đúng/sai hai ô radio mỗi mệnh đề; giữ read-only/disabled và input ngắn. |
| [frontend/presentation/components/Exam/PracticeShell.tsx](<../frontend/presentation/components/Exam/PracticeShell.tsx>) | Thêm wide/backHref/backLabel tùy chọn, layout rộng riêng trang làm đề; caller khác giữ layout mặc định. |
| [frontend/presentation/components/Exam/PracticeAnswerOption.tsx](<../frontend/presentation/components/Exam/PracticeAnswerOption.tsx>) | Component mới: native radio/label dùng chung, selected/hover/focus/disabled và marker phương án. |
| [frontend/presentation/components/Exam/PracticeQuestionTracker.tsx](<../frontend/presentation/components/Exam/PracticeQuestionTracker.tsx>) | Component mới: tiến độ, nhóm số câu, trạng thái hoàn thành/partial/unanswered/active và điều hướng. |
| [frontend/presentation/hooks/Exam/usePractice.ts](<../frontend/presentation/hooks/Exam/usePractice.ts>) | Kết nối progress vào state trả về; giữ submit/idempotency/khóa/cache/chuyển kết quả. |
| [frontend/presentation/hooks/Exam/usePracticeProgress.ts](<../frontend/presentation/hooks/Exam/usePracticeProgress.ts>) | Hook mới: tính progress, theo dõi viewport bằng scroll/resize+rAF, nhảy/focus câu, reduced motion và cleanup. |
| [frontend/presentation/utils/practiceProgress.ts](<../frontend/presentation/utils/practiceProgress.ts>) | Util/types mới: xác định trạng thái trả lời đúng từng loại, tổng hợp tiến độ và anchor. |
| [codex/development-decisions.md](<../codex/development-decisions.md>) | Ghi nhận scope giao diện/tracking đã confirm. |
| [codex/current-status.md](<../codex/current-status.md>) | Trạng thái implementation và validation có giới hạn. |
| [codex/module-map.md](<../codex/module-map.md>) | Call graph component/hook/util và props mới. |
| [codex/business-flows.md](<../codex/business-flows.md>) | Trạng thái tiến độ, chọn đáp án, điều hướng và giữ luồng submit. |
| [codex/source-catalog.md](<../codex/source-catalog.md>) | Đồng bộ inventory symbols mới/thay đổi. |
| [codex/practice-ui-implementation-report.md](<../codex/practice-ui-implementation-report.md>) | Báo cáo này: toàn bộ files, behavior, validation và giới hạn. |
