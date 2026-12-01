import { QuestionAnswer } from "@/domain/entities/practice.entity";
import { Content } from "@/domain/entities/exam.entity";

export function answerContent(answer: QuestionAnswer | null): Content {
  return (
    answer?.content ?? {
      template: answer?.explanation ?? "",
      variables: { math: {}, image: {} },
    }
  );
}
