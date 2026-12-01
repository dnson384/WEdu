import {
  PracticeQuestion,
  PracticeResponse,
} from "@/domain/entities/practice.entity";

export type PracticeResponseState = "unanswered" | "partial" | "complete";
export interface PracticeProgressItem {
  id: string;
  order: number;
  type: string;
  state: PracticeResponseState;
}
export function practiceResponseState(
  question: PracticeQuestion,
  response?: PracticeResponse,
): PracticeResponseState {
  if (!response) return "unanswered";
  if (question.type === "Nhiều lựa chọn")
    return Number.isInteger(response.choice) &&
      response.choice !== null &&
      response.choice >= 0 &&
      response.choice < question.options.length
      ? "complete"
      : "unanswered";
  if (question.type === "Trả lời ngắn")
    return response.text?.trim() ? "complete" : "unanswered";
  if (question.type === "Đúng sai") {
    const selected = question.options.filter(
      (_, i) => typeof response.statements?.[i] === "boolean",
    ).length;
    if (!selected) return "unanswered";
    return selected === question.options.length ? "complete" : "partial";
  }
  return "unanswered";
}
export function practiceProgress(
  questions: PracticeQuestion[],
  responses: Record<string, PracticeResponse>,
) {
  const items: PracticeProgressItem[] = questions.map((question, i) => ({
    id: question.id,
    order: i + 1,
    type: question.type,
    state: practiceResponseState(question, responses[question.id]),
  }));
  const complete = items.filter((item) => item.state === "complete").length;
  const partial = items.filter((item) => item.state === "partial").length;
  return {
    items,
    total: items.length,
    complete,
    partial,
    unanswered: items.length - complete - partial,
    percent: items.length ? Math.round((complete / items.length) * 100) : 0,
  };
}
export function practiceQuestionAnchor(id: string) {
  return `practice-question-${id}`;
}

export interface PracticeQuestionSection {
  type: string;
  order: number;
  questions: { question: PracticeQuestion; order: number }[];
}

export function practiceQuestionSections(
  questions: PracticeQuestion[],
): PracticeQuestionSection[] {
  const grouped = new Map<string, PracticeQuestionSection["questions"]>();
  questions.forEach((question, index) => {
    const items = grouped.get(question.type) ?? [];
    items.push({ question, order: index + 1 });
    grouped.set(question.type, items);
  });
  return Array.from(grouped, ([type, items], index) => ({
    type,
    order: index + 1,
    questions: items,
  }));
}
