"use client";
import { useEffect, useRef, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { isAxiosError } from "axios";
import { useRouter } from "next/navigation";
import {
  PracticeQuestion,
  PracticeResponse,
  PracticeSubmission,
} from "@/domain/entities/practice.entity";
import { practiceService } from "@/presentation/services/PracticeService";
import usePracticeProgress from "./usePracticeProgress";

import useAuth from "@/presentation/hooks/Auth/useAuth";

const emptyQuestions: PracticeQuestion[] = [];

export function practiceError(error: unknown) {
  return isAxiosError(error)
    ? error.response?.data?.message || "Chưa thể kết nối dịch vụ"
    : "Chưa thể xử lý yêu cầu";
}
export default function usePractice(examId: string) {
  const router = useRouter();
  const queryClient = useQueryClient();
  const { user } = useAuth();
  const query = useQuery({
    queryKey: ["practice", user.id, examId],
    queryFn: () => practiceService.prepare(examId),
    enabled: !!user.id && !!examId,
    retry: false,
    refetchOnWindowFocus: false,
    staleTime: 0,
  });
  const [responses, setResponses] = useState<Record<string, PracticeResponse>>(
    {},
  );
  const [started, setStarted] = useState(
    () =>
      queryClient.getQueryData([
        "practice-start-confirmed",
        user.id,
        examId,
      ]) === true &&
      !!query.data &&
      !query.data.reasons.length &&
      !query.isPending &&
      !query.error,
  );
  const [locked, setLocked] = useState(false);
  const [isNavigating, setIsNavigating] = useState(false);
  const inFlight = useRef(false);
  const [message, setMessage] = useState<string | null>(null);
  const [savedAttemptId, setSavedAttemptId] = useState<string | null>(null);
  const progress = usePracticeProgress(
    query.data?.questions ?? emptyQuestions,
    responses,
    started,
  );
  const submission = useRef<PracticeSubmission | null>(null);
  const done = useRef(false);
  const version = useRef(started && query.data ? query.data.version : "");
  useEffect(() => {
    queryClient.removeQueries({
      queryKey: ["practice-start-confirmed", user.id, examId],
      exact: true,
    });
  }, [queryClient, user.id, examId]);
  const mutation = useMutation({
    retry: false,
    mutationFn: async () => {
      if (!submission.current) {
        submission.current = {
          version: version.current,
          idempotencyKey: crypto.randomUUID(),
          responses: Object.values(responses),
        };
        setLocked(true);
      }
      return practiceService.submit(examId, submission.current);
    },
    onSuccess: (result) => {
      if (!result?.id || !result.result) {
        setMessage(
          "Chưa nhận được đầy đủ đáp án và điểm. Vui lòng gửi lại cùng bài nộp để kiểm tra kết quả.",
        );
        return;
      }
      queryClient.setQueryData(["attempt-result", user.id, result.id], result);
      done.current = true;
      setIsNavigating(true);
      router.replace(`/exam/attempts/${result.id}`);
    },
    onMutate: () => setMessage(null),
    onError: (error) => {
      done.current = false;
      setIsNavigating(false);
      setMessage(practiceError(error));
      if (
        isAxiosError(error) &&
        typeof error.response?.data?.attemptId === "string"
      )
        setSavedAttemptId(error.response.data.attemptId);
    },
    onSettled: () => {
      if (!done.current) inFlight.current = false;
    },
  });
  useEffect(() => {
    if (!started) return;
    const listener = (event: BeforeUnloadEvent) => {
      if (!done.current) event.preventDefault();
    };
    window.addEventListener("beforeunload", listener);
    return () => window.removeEventListener("beforeunload", listener);
  }, [started]);
  const needsStartConfirmation =
    !!query.data &&
    !query.data.reasons.length &&
    !query.isPending &&
    !query.error &&
    !started;
  function start() {
    if (needsStartConfirmation && query.data) {
      version.current = query.data.version;
      setStarted(true);
    }
  }
  function change(response: PracticeResponse) {
    if (!submission.current)
      setResponses((previous) => ({
        ...previous,
        [response.questionId]: response,
      }));
  }
  return {
    ...query,
    user,
    responses,
    progress,
    started,
    needsStartConfirmation,
    start,
    cancelStart: () => router.replace(`/exam/${examId}`),
    change,
    submit: () => {
      if (inFlight.current || done.current) return;
      inFlight.current = true;
      mutation.mutate();
    },
    isSubmitting: mutation.isPending || isNavigating,
    locked,
    message,
    savedAttemptId,
  };
}
