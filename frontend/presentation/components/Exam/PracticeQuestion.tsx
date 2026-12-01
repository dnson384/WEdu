import {
  PracticeQuestion as Question,
  PracticeResponse,
} from "@/domain/entities/practice.entity";
import { QuestionAnswerFeedback } from "@/presentation/utils/answerFeedback";
import { answerFeedbackStyles } from "./resultPresentation";
import QuestionContent from "./QuestionContent";
import MultipleChoiceContent from "./MultipleChoiceContent";
import PracticeAnswerOption from "./PracticeAnswerOption";

export default function PracticeQuestion({
  question,
  order,
  response,
  onChange,
  disabled = false,
  embedded = false,
  showType = true,
  feedback,
}: {
  question: Question;
  order: number;
  response?: PracticeResponse;
  onChange?: (value: PracticeResponse) => void;
  disabled?: boolean;
  embedded?: boolean;
  showType?: boolean;
  feedback?: QuestionAnswerFeedback;
}) {
  const value: PracticeResponse = response || {
    questionId: question.id,
    choice: null,
    statements: null,
    text: null,
  };
  const interactive = !!onChange;
  return (
    <fieldset
      disabled={disabled}
      className={
        embedded
          ? "min-w-0 space-y-4"
          : interactive
            ? "min-w-0 space-y-5 rounded-2xl border border-gray-200/80 bg-white p-5 shadow-sm sm:p-6"
            : "bg-white rounded-xl border border-slate-200 p-5 space-y-4"
      }
    >
      <legend className="sr-only">
        Câu {order} — {question.type}
      </legend>
      {!embedded &&
        (interactive ? (
          <div className="flex flex-wrap items-center justify-between gap-2">
            {showType && (
              <span className="rounded-full bg-blue-50 px-3 py-1 text-xs font-medium text-blue-700">
                {question.type}
              </span>
            )}
            <span className="text-xs text-gray-500">
              {question.type === "Nhiều lựa chọn"
                ? "Chọn một đáp án"
                : question.type === "Đúng sai"
                  ? "Chọn đúng hoặc sai cho từng mệnh đề"
                  : "Nhập câu trả lời"}
            </span>
          </div>
        ) : (
          showType && (
            <p className="text-sm font-semibold text-slate-500">
              {question.type}
            </p>
          )
        ))}
      <QuestionContent
        order={order}
        template={question.question.template}
        variables={question.question.variables}
      />
      <div className="space-y-3">
        {question.options.map((option, index) => {
          const marker = String.fromCharCode(
            (question.type === "Đúng sai" ? 97 : 65) + index,
          );
          const content = (
            <MultipleChoiceContent
              template={option.template}
              variables={option.variables}
            />
          );
          if (question.type === "Nhiều lựa chọn" && onChange)
            return (
              <PracticeAnswerOption
                key={index}
                name={`practice-${question.id}`}
                value={String(index)}
                marker={marker}
                checked={value.choice === index}
                feedback={feedback?.choice}
                disabled={disabled}
                onSelect={() => {
                  if (!disabled) onChange({ ...value, choice: index });
                }}
              >
                {content}
              </PracticeAnswerOption>
            );
          if (question.type === "Đúng sai" && onChange)
            return (
              <fieldset
                key={index}
                className="min-w-0 rounded-xl border border-gray-200 p-4"
              >
                <legend className="sr-only">
                  Câu {order}, mệnh đề {marker}
                </legend>
                <div className="mb-3 flex items-start gap-3">
                  <span className="font-semibold text-gray-700">{marker}.</span>
                  <div className="min-w-0 flex-1">{content}</div>
                </div>
                <div className="grid grid-cols-2 gap-3">
                  {[true, false].map((selection) => (
                    <PracticeAnswerOption
                      key={String(selection)}
                      name={`practice-${question.id}-statement-${index}`}
                      value={String(selection)}
                      checked={value.statements?.[index] === selection}
                      feedback={feedback?.statements[index]}
                      disabled={disabled}
                      onSelect={() => {
                        if (disabled) return;
                        const statements = question.options.map((_, i) =>
                          i === index
                            ? selection
                            : (value.statements?.[i] ?? null),
                        );
                        onChange({ ...value, statements });
                      }}
                    >
                      {selection ? "Đúng" : "Sai"}
                    </PracticeAnswerOption>
                  ))}
                </div>
              </fieldset>
            );
          return (
            <div key={index} className="flex items-start gap-3">
              <span>{marker}.</span>
              <div className="min-w-0 flex-1">{content}</div>
            </div>
          );
        })}
      </div>
      {question.type === "Trả lời ngắn" && onChange && (
        <label className="block text-sm font-medium text-gray-700">
          Câu trả lời (kèm đơn vị nếu có)
          <input
            type="text"
            className={`mt-2 block w-full rounded-xl border px-4 py-3 font-normal outline-none transition placeholder:text-gray-400 focus:border-blue-500 focus:ring-2 focus:ring-blue-500/20 ${feedback ? answerFeedbackStyles[feedback.text].className + " disabled:cursor-default" : "border-gray-200 bg-white text-gray-900 disabled:cursor-not-allowed disabled:bg-gray-50 disabled:text-gray-500"}`}
            aria-invalid={feedback?.text === "wrong" ? true : undefined}
            placeholder="Nhập đáp án của bạn…"
            disabled={disabled}
            maxLength={1000}
            value={value.text || ""}
            onChange={(event) => {
              if (!disabled) onChange({ ...value, text: event.target.value });
            }}
          />
        </label>
      )}
    </fieldset>
  );
}
