export function questionCommandCount(
  questionType: string,
  questionCount: number,
): number {
  return questionCount * (questionType === "Đúng sai" ? 4 : 1);
}
