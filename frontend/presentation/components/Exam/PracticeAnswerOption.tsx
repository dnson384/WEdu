import { ReactNode } from "react";
import { AttemptQuestionState } from "@/presentation/utils/attemptResult";
import { answerFeedbackStyles } from "./resultPresentation";

export default function PracticeAnswerOption({
  name,
  value,
  checked,
  disabled,
  onSelect,
  marker,
  feedback,
  children,
}: {
  name: string;
  value: string;
  checked: boolean;
  disabled: boolean;
  onSelect: () => void;
  marker?: string;
  feedback?: AttemptQuestionState;
  children: ReactNode;
}) {
  const selectedClass = feedback
    ? answerFeedbackStyles[feedback].className
    : "border-blue-500 bg-blue-50 text-blue-950";
  const accentClass =
    checked && feedback
      ? answerFeedbackStyles[feedback].accentClassName
      : "accent-blue-600";
  return (
    <label
      className={`flex min-w-0 items-start gap-3 rounded-xl border p-4 transition focus-within:ring-2 focus-within:ring-blue-500/30 ${disabled ? (feedback ? "cursor-default" : "cursor-not-allowed opacity-60") : "cursor-pointer hover:border-blue-300"} ${checked ? selectedClass : "border-gray-200 bg-white text-gray-700"}`}
    >
      <input
        type="radio"
        name={name}
        value={value}
        checked={checked}
        disabled={disabled}
        onChange={onSelect}
        className={`mt-1 h-4 w-4 shrink-0 ${accentClass}`}
        aria-invalid={checked && feedback === "wrong" ? true : undefined}
      />
      {marker && <span className="font-semibold">{marker}.</span>}
      <span className="min-w-0 flex-1 break-words leading-relaxed">
        {children}
      </span>
    </label>
  );
}
