"use client";
import { useState } from "react";
import {
  AnswerDetail,
  QuestionAnswer,
} from "@/domain/entities/practice.entity";

import useQuestionContentEditor from "./useQuestionContentEditor";
import { answerContent } from "@/presentation/utils/answerContent";
import {
  contentError,
  createContentDraft,
  contentReferences,
  serializeContent,
} from "@/presentation/utils/questionContentEditor";

export default function useAnswerEditor(item: AnswerDetail, locked: boolean) {
  const existing = item.answer;
  const [choice, setChoice] = useState(existing?.choice ?? 0);
  const [statements, setStatements] = useState<boolean[]>(
    existing?.statements || item.question.options.map(() => false),
  );
  const [numeric, setNumeric] = useState(
    existing?.numericValue !== null && existing?.numericValue !== undefined,
  );
  const [value, setValue] = useState(String(existing?.numericValue ?? ""));
  const [tolerance, setTolerance] = useState(
    String(existing?.tolerance ?? "0"),
  );
  const [unit, setUnit] = useState(existing?.unit || "");
  const [accepted, setAccepted] = useState(
    existing?.accepted?.join("\n") || "",
  );
  const editor = useQuestionContentEditor(
    () => ({ content: createContentDraft(answerContent(existing)) }),
    locked,
  );
  const [error, setError] = useState<string | null>(null);
  function answer(): FormData | null {
    const short = item.question.type === "Trả lời ngắn";
    const problem = contentError(editor.contents.content);
    if (problem) {
      setError(problem);
      return null;
    }
    if (
      (short &&
        numeric &&
        (!value.trim() ||
          !tolerance.trim() ||
          !Number.isFinite(Number(value)) ||
          !Number.isFinite(Number(tolerance)) ||
          Number(tolerance) < 0)) ||
      (short && !numeric && !accepted.trim())
    ) {
      setError("Cần lời giải, đáp án hợp lệ và sai số không âm.");
      return null;
    }
    setError(null);
    const answerValue: QuestionAnswer = {
      choice: item.question.type === "Nhiều lựa chọn" ? choice : null,
      statements: item.question.type === "Đúng sai" ? statements : null,
      accepted:
        short && !numeric
          ? accepted
              .split("\n")
              .map((s) => s.trim())
              .filter(Boolean)
          : null,
      numericValue: short && numeric ? Number(value) : null,
      tolerance: short && numeric ? Number(tolerance) : null,
      unit: short && numeric ? unit.trim() : null,
      content: serializeContent(editor.contents.content),
    };
    const data = new FormData();
    for (const ref of contentReferences(
      editor.contents.content.template,
      "img",
    )) {
      const file = editor.contents.content.image[ref]?.file;
      if (file) data.append(`content.${ref}`, file);
    }
    if (Array.from(data.keys()).length > 10) {
      setError("Chỉ tải tối đa 10 ảnh mỗi lần lưu.");
      return null;
    }
    data.set(
      "payload",
      new Blob(
        [JSON.stringify({ updatedAt: item.updatedAt, answer: answerValue })],
        { type: "application/json" },
      ),
      "payload.json",
    );
    return data;
  }
  return {
    choice,
    setChoice,
    statements,
    setStatements,
    numeric,
    setNumeric,
    value,
    setValue,
    tolerance,
    setTolerance,
    unit,
    setUnit,
    accepted,
    setAccepted,
    editor,
    error: error || editor.error,
    answer,
  };
}
