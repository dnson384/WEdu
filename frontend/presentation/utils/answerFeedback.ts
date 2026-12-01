import { AttemptQuestionResult, AttemptQuestionState } from "./attemptResult";

export interface QuestionAnswerFeedback {
  choice: AttemptQuestionState;
  statements: AttemptQuestionState[];
  text: AttemptQuestionState;
}

export function questionAnswerFeedback(
  item: AttemptQuestionResult,
): QuestionAnswerFeedback {
  const response = item.response;
  const answer = item.score?.answer;
  const graded = item.state !== "ungraded" && !!answer;
  const selectedChoice = response?.choice;
  const expectedChoice = answer?.choice;
  const choice: AttemptQuestionState =
    graded &&
    typeof selectedChoice === "number" &&
    typeof expectedChoice === "number" &&
    expectedChoice >= 0 &&
    expectedChoice < item.question.options.length
      ? selectedChoice === expectedChoice
        ? "correct"
        : "wrong"
      : "ungraded";
  return {
    choice,
    statements: item.question.options.map((_, index) => {
      const selected = response?.statements?.[index];
      const expected = answer?.statements?.[index];
      return graded &&
        typeof selected === "boolean" &&
        typeof expected === "boolean"
        ? selected === expected
          ? "correct"
          : "wrong"
        : "ungraded";
    }),
    text: response?.text?.trim() ? item.state : "ungraded",
  };
}
