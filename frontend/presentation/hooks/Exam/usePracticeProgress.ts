"use client";
import { useMemo } from "react";
import useQuestionNavigation from "./useQuestionNavigation";
import {
  PracticeQuestion,
  PracticeResponse,
} from "@/domain/entities/practice.entity";
import {
  practiceProgress,
  practiceQuestionSections,
} from "@/presentation/utils/practiceProgress";

export default function usePracticeProgress(
  questions: PracticeQuestion[],
  responses: Record<string, PracticeResponse>,
  enabled: boolean,
) {
  const progress = useMemo(
    () => practiceProgress(questions, responses),
    [questions, responses],
  );
  const sections = useMemo(
    () => practiceQuestionSections(questions),
    [questions],
  );
  const ids = useMemo(
    () => questions.map((question) => question.id),
    [questions],
  );
  const navigation = useQuestionNavigation(ids, enabled);
  return { ...progress, sections, ...navigation };
}
