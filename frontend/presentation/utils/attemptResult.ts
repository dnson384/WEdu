import {
  AttemptDetail,
  PracticeQuestion,
  PracticeResponse,
  PracticeScore,
} from "@/domain/entities/practice.entity";
import { practiceQuestionSections } from "./practiceProgress";

export type AttemptQuestionState = "correct" | "partial" | "wrong" | "ungraded";
export interface AttemptQuestionResult {
  question: PracticeQuestion;
  order: number;
  response?: PracticeResponse;
  score?: PracticeScore;
  state: AttemptQuestionState;
}

export function attemptQuestionState(
  score?: PracticeScore,
): AttemptQuestionState {
  if (
    !score ||
    !Number.isFinite(score.earned) ||
    !Number.isFinite(score.maximum) ||
    score.maximum <= 0 ||
    score.earned < 0
  )
    return "ungraded";
  if (score.earned === 0) return "wrong";
  const tolerance =
    Number.EPSILON *
    Math.max(Math.abs(score.maximum), Math.abs(score.earned)) *
    8;
  if (
    score.earned >= score.maximum ||
    Math.abs(score.earned - score.maximum) <= tolerance
  )
    return "correct";
  return "partial";
}

export function attemptResultSummary(attempt?: AttemptDetail) {
  const questions = attempt?.questions ?? [];
  const scores = new Map(
    attempt?.result?.scores.map((score) => [score.questionId, score]) ?? [],
  );
  const responses = new Map(
    attempt?.responses.map((response) => [response.questionId, response]) ?? [],
  );
  const items: AttemptQuestionResult[] = questions.map((question, index) => {
    const score = scores.get(question.id);
    return {
      question,
      order: index + 1,
      response: responses.get(question.id),
      score,
      state: attemptQuestionState(score),
    };
  });
  const sections = practiceQuestionSections(questions).map((section) => ({
    type: section.type,
    order: section.order,
    questions: section.questions.map((item) => items[item.order - 1]),
  }));
  return {
    items,
    sections,
    total: items.length,
    correct: items.filter((item) => item.state === "correct").length,
    partial: items.filter((item) => item.state === "partial").length,
    wrong: items.filter((item) => item.state === "wrong").length,
    ungraded: items.filter((item) => item.state === "ungraded").length,
  };
}

export function formatPracticePoints(value: number) {
  return new Intl.NumberFormat("vi-VN", { maximumFractionDigits: 3 }).format(
    value,
  );
}
