# Heading theo phần ở trang làm đề — 2026-11-30

## Thay đổi

Trước đây trang làm đề render danh sách câu phẳng và mỗi card có badge loại. Hiện trang render heading theo nhóm: Phần 1. Nhiều lựa chọn, Phần 2. Đúng sai, Phần 3. Trả lời ngắn với snapshot BE chuẩn của đề đủ điều kiện. Card trên trang làm đề dùng showType=false để bỏ nhãn lặp; giữ hướng dẫn chọn/nhập, controls và legend cho accessibility.

practiceQuestionSections nhóm theo thứ tự loại xuất hiện, giữ câu theo thứ tự gốc trong mỗi nhóm và order là index toàn đề+1. usePracticeProgress memoize sections riêng theo questions. Không mutate câu hỏi hoặc thay đổi version/responses/submit. Anchor practice-question-ID, tracker numbering/active state giữ nguyên; số câu không bắt đầu lại trong mỗi phần.

PracticeQuestion.showType mặc định true; các caller hiện có ở kết quả/moderator giữ tương thích. Không đổi backend/API/schema/quyền/điểm, không thêm dependency/test framework hoặc component mới.

## Validation

- Scoped Prettier --write trước kiểm tra: `npx.cmd --no-install prettier --write <4 files>` đạt.
- Scoped `npx.cmd eslint <4 files>` đạt.
- `npx.cmd tsc --noEmit --incremental false` đạt.
- `npm.cmd run build` đạt.
- Harness tạm ngoài repo (TypeScript transpile + React SSR/mock boundaries), **3 nhóm đạt**:
  1. Grouping: đúng nhóm/thứ tự/global numbers, đề rỗng/một nhóm và không mutate input.
  2. Card: showType=false bỏ nhãn nhìn thấy nhưng giữ hướng dẫn/control; default/read-only vẫn có nhãn.
  3. Trang: đúng3 headings, anchor duy nhất theo ID, Câu1–4 liên tục trong fixture và aria-current tracker giữ.
- Không đổi Java nên không chạy backend tests. Không tương tác browser thật hoặc kiểm screenshot; SSR không chứng nhận layout/click end-to-end.
- Không commit/push; các thay đổi trước task được giữ nguyên.

## Files thay đổi

Tổng10 files:4 frontend và6 docs.

| File | Thay đổi |
| --- | --- |
| [frontend/app/(site)/exam/[examId]/practice/page.tsx](<../frontend/app/(site)/exam/[examId]/practice/page.tsx>) | Render section/h2 Phần N. Loại câu hỏi, card ẩn nhãn, giữ global order/anchor/response/disabled. |
| [frontend/presentation/components/Exam/PracticeQuestion.tsx](<../frontend/presentation/components/Exam/PracticeQuestion.tsx>) | Thêm showType default true để ẩn riêng nhãn loại khi yêu cầu, giữ hướng dẫn và legend. |
| [frontend/presentation/hooks/Exam/usePracticeProgress.ts](<../frontend/presentation/hooks/Exam/usePracticeProgress.ts>) | Memoize sections theo questions và trả cho page; giữ tracking/progress/navigation. |
| [frontend/presentation/utils/practiceProgress.ts](<../frontend/presentation/utils/practiceProgress.ts>) | Thêm PracticeQuestionSection và practiceQuestionSections, không mutate snapshot hoặc reset order theo nhóm. |
| [codex/development-decisions.md](<../codex/development-decisions.md>) | Ghi nhận scope heading/card đã confirm. |
| [codex/current-status.md](<../codex/current-status.md>) | Implementation, kết quả validation và giới hạn. |
| [codex/module-map.md](<../codex/module-map.md>) | Mapping helper/hook/section/card và props mới. |
| [codex/source-catalog.md](<../codex/source-catalog.md>) | Inventory symbols/types/props mới. |
| [codex/business-flows.md](<../codex/business-flows.md>) | Grouping/numbering/tracking và tương thích caller khác. |
| [codex/practice-section-headings-report.md](<../codex/practice-section-headings-report.md>) | Báo cáo này: toàn bộ files, behavior và commands/validation. |
