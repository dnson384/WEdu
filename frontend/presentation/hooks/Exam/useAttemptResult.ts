"use client";
import { useMemo, useRef } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { practiceService } from "@/presentation/services/PracticeService";
import { attemptResultSummary } from "@/presentation/utils/attemptResult";
import useQuestionNavigation from "./useQuestionNavigation";
import useAuth from "@/presentation/hooks/Auth/useAuth";

export default function useAttemptResult(id: string) {
  const { user } = useAuth();
  const client = useQueryClient();
  const retryInFlight = useRef(false);
  const query = useQuery({
    queryKey: ["attempt-result", user.id, id],
    queryFn: () => practiceService.detail(id),
    enabled: !!user.id && !!id,
    retry: false,
    refetchInterval: (q) =>
      q.state.data?.status === "OFFICIAL" ? false : 5000,
  });
  const retry = useMutation({
    retry: false,
    mutationFn: async () => {
      const result = await practiceService.retry(id);
      if (result?.id !== id || !result.result)
        throw new Error("Chưa nhận đủ đáp án và điểm");
      return result;
    },
    onSuccess: (result) =>
      client.setQueryData(["attempt-result", user.id, id], result),
    onSettled: () => {
      retryInFlight.current = false;
    },
  });
  const summary = useMemo(() => attemptResultSummary(query.data), [query.data]);
  const ids = useMemo(
    () => summary.items.map((item) => item.question.id),
    [summary.items],
  );
  const navigation = useQuestionNavigation(
    ids,
    !!query.data && !retry.isPending,
  );
  const retryAnswers = () => {
    if (retryInFlight.current) return;
    retryInFlight.current = true;
    retry.mutate();
  };
  return { ...query, retry, retryAnswers, user, summary, ...navigation };
}
