import {
  AttemptQuestionResult,
  formatPracticePoints,
} from "@/presentation/utils/attemptResult";
import { questionAnswerFeedback } from "@/presentation/utils/answerFeedback";
import PracticeQuestion from "./PracticeQuestion";
import AnswerView from "./AnswerView";
import { resultStateStyles } from "./resultPresentation";

export default function AttemptResultQuestion({
  item,
}: {
  item: AttemptQuestionResult;
}) {
  const style = resultStateStyles[item.state];
  return (
    <article
      className="overflow-hidden rounded-2xl border border-gray-200/80 bg-white shadow-sm"
      aria-label={`Kết quả câu ${item.order}`}
    >
      <header className="flex flex-wrap items-center justify-between gap-2 border-b border-gray-100 px-5 py-4 sm:px-6">
        <span
          className={`rounded-full px-3 py-1 text-xs font-semibold ${style.badgeClassName}`}
        >
          {style.label}
        </span>
        {item.score && (
          <p className="text-sm font-semibold text-gray-900">
            {formatPracticePoints(item.score.earned)} /{" "}
            {formatPracticePoints(item.score.maximum)} điểm
          </p>
        )}
      </header>
      <div className="space-y-5 p-5 sm:p-6">
        <p className="text-xs font-semibold uppercase tracking-wide text-gray-500">
          Câu hỏi và câu trả lời của bạn
        </p>
        <div className="overflow-x-auto">
          <PracticeQuestion
            question={item.question}
            order={item.order}
            response={item.response}
            feedback={questionAnswerFeedback(item)}
            onChange={() => {}}
            disabled
            embedded
          />
        </div>
        <section
          className="rounded-xl border border-blue-100 bg-blue-50/50 p-4 sm:p-5"
          aria-label={`Đáp án và lời giải câu ${item.order}`}
        >
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <h3 className="text-sm font-semibold text-gray-900">
              Đáp án và lời giải
            </h3>
            {item.score && (
              <span
                className={`rounded-full px-2.5 py-1 text-xs font-medium ${item.score.official ? "bg-emerald-50 text-emerald-700" : "bg-amber-50 text-amber-800"}`}
              >
                {item.score.official ? "Đáp án chính thức" : "Đáp án dự kiến"}
              </span>
            )}
          </div>
          {item.score ? (
            <AnswerView answer={item.score.answer} />
          ) : (
            <p className="text-sm leading-relaxed text-gray-500">
              Chưa đủ đáp án để chấm bài. Màu kết quả sẽ được cập nhật sau khi
              có điểm.
            </p>
          )}
        </section>
      </div>
    </article>
  );
}
