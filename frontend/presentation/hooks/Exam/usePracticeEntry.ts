"use client";
import { useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import useAuth from "@/presentation/hooks/Auth/useAuth";
import { practiceService } from "@/presentation/services/PracticeService";

export default function usePracticeEntry(examId: string) {
  const { user } = useAuth();
  const router = useRouter();
  const queryClient = useQueryClient();
  const [confirmationOpen, setConfirmationOpen] = useState(false);
  const navigating = useRef(false);
  const isTeacher = user.role === "ROLE_TEACHER";
  const query = useQuery({
    queryKey: ["practice", user.id, examId],
    queryFn: () => practiceService.prepare(examId),
    enabled: !!examId && isTeacher,
    retry: false,
    refetchOnWindowFocus: false,
  });

  const canStart =
    isTeacher && !!query.data && !query.data.reasons.length && !query.error;
  return {
    ...query,
    isTeacher,
    confirmationOpen: confirmationOpen && canStart,
    openConfirmation: () => {
      if (canStart && !navigating.current) setConfirmationOpen(true);
    },
    closeConfirmation: () => setConfirmationOpen(false),
    confirmStart: () => {
      if (!canStart || navigating.current) return;
      navigating.current = true;
      queryClient.setQueryData(
        ["practice-start-confirmed", user.id, examId],
        true,
      );
      setConfirmationOpen(false);
      router.push(`/exam/${examId}/practice`);
    },
  };
}
