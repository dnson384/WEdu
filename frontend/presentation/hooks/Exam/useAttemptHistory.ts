"use client";
import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { practiceService } from "@/presentation/services/PracticeService";
import useAuth from "@/presentation/hooks/Auth/useAuth";

export default function useAttemptHistory(examId?: string) {
  const { user } = useAuth();
  const [page, setPage] = useState(0);
  const query = useQuery({
    queryKey: ["attempt-history", user.id, examId, page],
    queryFn: () => practiceService.history(page, examId),
    enabled: !!user.id,
    retry: false,
  });
  const pageSize = query.data?.pageSize || 20;
  const totalPages = Math.max(
    1,
    Math.ceil((query.data?.total || 0) / pageSize),
  );
  const canPrevious = page > 0 && !query.isFetching;
  const canNext = !!query.data && page + 1 < totalPages && !query.isFetching;
  return {
    ...query,
    page,
    totalPages,
    canPrevious,
    canNext,
    previousPage: () => {
      if (canPrevious) setPage((p) => p - 1);
    },
    nextPage: () => {
      if (canNext) setPage((p) => p + 1);
    },
  };
}
