import QuestionTrackerGrid from "./QuestionTrackerGrid";
import { ListChecks } from "lucide-react";
import { PracticeProgressItem } from "@/presentation/utils/practiceProgress";

const stateClasses = {
  complete: "border-blue-600 bg-blue-600 text-white",
  partial: "border-amber-300 bg-amber-50 text-amber-800",
  unanswered: "border-gray-200 bg-white text-gray-600",
};
const stateLabels = {
  complete: "Hoàn thành",
  partial: "Làm một phần",
  unanswered: "Chưa làm",
};
export default function PracticeQuestionTracker({
  items,
  complete,
  partial,
  unanswered,
  percent,
  activeId,
  onNavigate,
}: {
  items: PracticeProgressItem[];
  complete: number;
  partial: number;
  unanswered: number;
  percent: number;
  activeId: string | null;
  onNavigate: (id: string) => void;
}) {
  return (
    <section
      className="rounded-2xl border border-gray-200/80 bg-white p-5 shadow-sm"
      aria-label="Theo dõi câu hỏi"
    >
      <h2 className="flex items-center gap-2 font-semibold text-gray-900">
        <ListChecks size={20} className="text-blue-600" aria-hidden="true" />
        Tiến độ làm bài
      </h2>
      <div className="mt-4 flex items-end justify-between gap-2">
        <p className="text-sm text-gray-500">
          <strong className="text-2xl text-gray-900">{complete}</strong> /{" "}
          {items.length} câu hoàn thành
        </p>
        <span className="text-sm font-semibold text-blue-600">{percent}%</span>
      </div>
      <div
        className="mt-3 h-2 overflow-hidden rounded-full bg-gray-100"
        role="progressbar"
        aria-label="Tiến độ hoàn thành"
        aria-valuemin={0}
        aria-valuemax={items.length}
        aria-valuenow={complete}
      >
        <div
          className="h-full rounded-full bg-blue-600 transition-[width]"
          style={{ width: `${percent}%` }}
        />
      </div>
      <p
        className="mt-3 text-xs leading-relaxed text-gray-500"
        aria-live="polite"
      >
        {unanswered} chưa làm · {partial} làm một phần
      </p>
      <QuestionTrackerGrid
        items={items}
        activeId={activeId}
        onNavigate={onNavigate}
        states={{
          complete: {
            label: stateLabels.complete,
            className: stateClasses.complete,
          },
          partial: {
            label: stateLabels.partial,
            className: stateClasses.partial,
          },
          unanswered: {
            label: stateLabels.unanswered,
            className: stateClasses.unanswered,
          },
        }}
        legendStates={["unanswered", "partial", "complete"]}
      />
      <p className="mt-4 text-xs leading-relaxed text-gray-500">
        Nhấn số câu để di chuyển. Câu đúng/sai hoàn thành khi đã chọn đủ các
        mệnh đề.
      </p>
    </section>
  );
}
