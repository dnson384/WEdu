import { AttemptQuestionState } from "@/presentation/utils/attemptResult";

export const resultStateStyles: Record<
  AttemptQuestionState,
  { label: string; className: string; badgeClassName: string }
> = {
  correct: {
    label: "Đúng",
    className: "border-emerald-600 bg-emerald-600 text-white",
    badgeClassName: "bg-emerald-50 text-emerald-700",
  },
  partial: {
    label: "Sai một phần",
    className: "border-amber-300 bg-amber-50 text-amber-800",
    badgeClassName: "bg-amber-50 text-amber-800",
  },
  wrong: {
    label: "Sai",
    className: "border-red-500 bg-red-500 text-white",
    badgeClassName: "bg-red-50 text-red-700",
  },
  ungraded: {
    label: "Chưa chấm",
    className: "border-gray-200 bg-white text-gray-600",
    badgeClassName: "bg-gray-100 text-gray-600",
  },
};
export const resultLegendStates: AttemptQuestionState[] = [
  "correct",
  "partial",
  "wrong",
  "ungraded",
];

export const answerFeedbackStyles: Record<
  AttemptQuestionState,
  { className: string; accentClassName: string }
> = {
  correct: {
    className: "border-emerald-500 bg-emerald-50 text-emerald-900",
    accentClassName: "accent-emerald-600",
  },
  wrong: {
    className: "border-red-400 bg-red-50 text-red-900",
    accentClassName: "accent-red-600",
  },
  partial: {
    className: "border-amber-300 bg-amber-50 text-amber-900",
    accentClassName: "accent-amber-600",
  },
  ungraded: {
    className: "border-gray-200 bg-white text-gray-700",
    accentClassName: "accent-gray-500",
  },
};
