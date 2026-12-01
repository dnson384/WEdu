import { ListChecks } from "lucide-react";
import { attemptResultSummary } from "@/presentation/utils/attemptResult";
import QuestionTrackerGrid from "./QuestionTrackerGrid";
import { resultLegendStates, resultStateStyles } from "./resultPresentation";

export default function AttemptResultTracker({
  summary,
  activeId,
  onNavigate,
}: {
  summary: ReturnType<typeof attemptResultSummary>;
  activeId: string | null;
  onNavigate: (id: string) => void;
}) {
  return (
    <section
      className="rounded-2xl border border-gray-200/80 bg-white p-5 shadow-sm"
      aria-label="Theo dõi kết quả câu hỏi"
    >
      <h2 className="flex items-center gap-2 font-semibold text-gray-900">
        <ListChecks size={20} className="text-blue-600" aria-hidden="true" />
        Kết quả từng câu
      </h2>
      <p className="mt-2 text-sm text-gray-500">
        {summary.total} câu hỏi trong bài kiểm tra
      </p>
      <div className="mt-4 grid grid-cols-2 gap-2" aria-live="polite">
        {resultLegendStates.map((state) => (
          <div
            key={state}
            className={`rounded-xl p-3 ${resultStateStyles[state].badgeClassName}`}
          >
            <p className="text-xl font-bold">{summary[state]}</p>
            <p className="mt-1 text-xs">{resultStateStyles[state].label}</p>
          </div>
        ))}
      </div>
      <QuestionTrackerGrid
        items={summary.items.map((item) => ({
          id: item.question.id,
          type: item.question.type,
          order: item.order,
          state: item.state,
        }))}
        states={resultStateStyles}
        legendStates={resultLegendStates}
        activeId={activeId}
        onNavigate={onNavigate}
      />
      <p className="mt-4 text-xs leading-relaxed text-gray-500">
        Nhấn số câu để xem câu trả lời và lời giải. Màu dựa trên điểm hiện tại
        và sẽ cập nhật nếu đáp án được duyệt lại.
      </p>
    </section>
  );
}
