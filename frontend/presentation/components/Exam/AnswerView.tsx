import ReferencedContent from "./ReferencedContent";
import { answerContent } from "@/presentation/utils/answerContent";
import { QuestionAnswer } from "@/domain/entities/practice.entity";

export default function AnswerView({ answer }: { answer: QuestionAnswer }) {
  return (
    <div className="space-y-2 text-sm">
      {answer.choice !== null && (
        <p>
          Đáp án: <strong>{String.fromCharCode(65 + answer.choice)}</strong>
        </p>
      )}
      {answer.statements && (
        <p>
          Đáp án:{" "}
          {answer.statements
            .map(
              (value, i) =>
                `${String.fromCharCode(97 + i)}) ${value ? "Đúng" : "Sai"}`,
            )
            .join("; ")}
        </p>
      )}
      {answer.numericValue !== null && (
        <p>
          Đáp án: {answer.numericValue} {answer.unit} · Sai số cho phép:{" "}
          {answer.tolerance}
        </p>
      )}
      {answer.numericValue === null && answer.accepted && (
        <p>Chấp nhận: {answer.accepted.join("; ")}</p>
      )}
      <div className="whitespace-pre-wrap break-words leading-relaxed">
        <ReferencedContent {...answerContent(answer)} />
      </div>
    </div>
  );
}
