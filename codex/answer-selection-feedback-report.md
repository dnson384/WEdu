# Rollback xanh lá và tô phương án đúng/sai — 2026-11-30

## Behavior

resultStateStyles.correct quay lại border/bg-emerald-600 và badge emerald-50/700, áp dụng đồng thời tracker/legend/counter/badge. Sai đỏ, partial vàng, chưa chấm xám giữ nguyên.

Trước đây mọi phương án đã chọn ở kết quả vẫn xanh dương giống đang làm. Hiện AttemptResultQuestion truyền feedback từ response và score.answer snapshot:
- MC: phương án đã chọn khớp choice đúng → xanh lá, khác → đỏ.
- TF: đối chiếu độc lập từng mệnh đề, bao gồm chọn Sai=false; cùng câu có thể có lựa chọn xanh và đỏ.
- Không tô phương án chưa chọn, không tự tô đáp án đúng chưa được chọn.
- Chưa score/chưa chấm/thiếu giá trị đối chiếu → trung tính.
- Input ngắn dùng state điểm backend, đúng xanh/sai đỏ/partial vàng, trống trung tính.

Control kết quả giữ disabled; feedback không bị opacity60 làm mờ, chọn sai có aria-invalid. Nhãn dự kiến/chính thức giữ riêng; việc đối chiếu chỉ để hiển thị, không tính lại điểm hoặc sửa response. PracticeQuestion/PracticeAnswerOption không nhận feedback ở trang làm bài vẫn chọn xanh dương như trước.

Không đổi API/backend/schema/Java/AI hoặc scoring/polling/navigation/Loader. Không thêm dependency/framework hoặc sửa các thay đổi đang có khác. Không commit/push.

## Validation

- Scoped `npx.cmd --no-install prettier --write <5 files>` trước validation: đạt.
- Scoped `npx.cmd eslint <5 files>`: đạt.
- `npx.cmd tsc --noEmit --incremental false`: đạt.
- `npm.cmd run build`: đạt.
- Harness Node tạm ngoài repo, TypeScript transpile + React SSR/pure helpers, **4 nhóm đạt**:
  1. Palette correct emerald và wrong/partial không đổi.
  2. Feedback choice0/đúng/sai, thiếu response/score, TF false/true/null độc lập và không mutate snapshot.
  3. Option selected đỏ/xanh, unchecked trắng, review không mờ, disabled/aria-invalid và live practice vẫn blue.
  4. Full cards MC/TF trộn đúng sai/input ngắn/chưa chấm và nhãn đáp án dự kiến.
- Không đổi Java nên không chạy backend suite. Chưa browser thật/screenshot hoặc AI/S3/Atlas; SSR không thay kiểm tra màu native disabled radio ở browser thật.

## Files thay đổi

Tổng11 files:5 frontend (1 mới,4 sửa) và6 docs.

| File | Thay đổi |
| --- | --- |
| [frontend/presentation/components/Exam/resultPresentation.ts](<../frontend/presentation/components/Exam/resultPresentation.ts>) | Rollback correct palette emerald; thêm answerFeedbackStyles chung cho radio/input. |
| [frontend/presentation/utils/answerFeedback.ts](<../frontend/presentation/utils/answerFeedback.ts>) | Mới: map snapshot response/score.answer thành feedback choice/statements/text; giữ ungraded/blank trung tính. |
| [frontend/presentation/components/Exam/AttemptResultQuestion.tsx](<../frontend/presentation/components/Exam/AttemptResultQuestion.tsx>) | Truyền feedback riêng cho readonly question ở trang kết quả. |
| [frontend/presentation/components/Exam/PracticeQuestion.tsx](<../frontend/presentation/components/Exam/PracticeQuestion.tsx>) | Nhận feedback optional, chuyển cho từng radio và tô input ngắn; default caller giữ nguyên. |
| [frontend/presentation/components/Exam/PracticeAnswerOption.tsx](<../frontend/presentation/components/Exam/PracticeAnswerOption.tsx>) | Chỉ tô phương án checked theo feedback; không mờ màu khi readonly, aria-invalid cho chọn sai; default vẫn blue. |
| [codex/development-decisions.md](<../codex/development-decisions.md>) | Ghi quyết định rollback emerald và scope feedback đã confirm. |
| [codex/current-status.md](<../codex/current-status.md>) | Implementation, tương thích và validation có giới hạn. |
| [codex/module-map.md](<../codex/module-map.md>) | Chuỗi helper/props/palette tại trang kết quả. |
| [codex/source-catalog.md](<../codex/source-catalog.md>) | Inventory helper/type/props/config mới. |
| [codex/business-flows.md](<../codex/business-flows.md>) | Cách tô lựa chọn/TF/input, neutral và giữ điểm backend. |
| [codex/answer-selection-feedback-report.md](<../codex/answer-selection-feedback-report.md>) | Báo cáo này: toàn bộ files và validation. |
