"use client";

import { useRef, useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { isAxiosError } from "axios";
import { PendingQuestionEntity } from "@/domain/entities/pendingQuestion.entity";
import { ModeratorService } from "@/presentation/services/ModeratorService";
import {
  contentError,
  contentReferences,
  createContentDraft,
  serializeContent,
} from "@/presentation/utils/questionContentEditor";

import useQuestionContentEditor from "./useQuestionContentEditor";

const service = new ModeratorService();

export default function usePendingQuestionEdit(
  question: PendingQuestionEntity,
  onSaved: () => void,
) {
  const [version] = useState(question.updatedAt);
  const [reviewRevision] = useState(question.reviewRevision);
  const saving = useRef(false);
  const mutation = useMutation({
    mutationFn: (data: FormData) =>
      service.editPendingQuestion(question.id, data),
    retry: false,
  });
  const editor = useQuestionContentEditor(
    () => ({
      question: createContentDraft(question.question),
      ...Object.fromEntries(
        question.options.map((content, index) => [
          `options.${index}`,
          createContentDraft(content),
        ]),
      ),
    }),
    mutation.isPending,
  );
  const { contents, error, setError } = editor;

  const submit = async () => {
    if (saving.current) return;
    for (const [section, content] of Object.entries(contents)) {
      const problem = contentError(content);
      if (problem) {
        setError(
          `${section === "question" ? "Câu hỏi" : `Phương án ${Number(section.split(".")[1]) + 1}`}: ${problem}`,
        );
        return;
      }
    }
    const data = new FormData();
    let fileCount = 0;
    for (const [section, content] of Object.entries(contents)) {
      for (const key of contentReferences(content.template, "img")) {
        const file = content.image[key]?.file;
        if (file) {
          data.set(`${section}.${key}`, file);
          fileCount++;
        }
      }
    }
    if (fileCount > 10) {
      setError("Chỉ tải tối đa 10 ảnh trong một lần lưu.");
      return;
    }
    data.set(
      "payload",
      new Blob(
        [
          JSON.stringify({
            updatedAt: version,
            reviewRevision,
            question: serializeContent(contents.question),
            options: question.options.map((_, index) =>
              serializeContent(contents[`options.${index}`]),
            ),
          }),
        ],
        { type: "application/json" },
      ),
      "payload.json",
    );
    saving.current = true;
    setError("");
    try {
      await mutation.mutateAsync(data);
    } catch (failure) {
      setError(
        isAxiosError<{ message?: string }>(failure)
          ? (failure.response?.data?.message ??
              "Không thể lưu câu hỏi. Vui lòng thử lại.")
          : "Không thể lưu câu hỏi. Vui lòng thử lại.",
      );
      return;
    } finally {
      saving.current = false;
    }
    onSaved();
  };

  return { ...editor, contents, error, isSaving: mutation.isPending, submit };
}
