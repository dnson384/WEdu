"use client";
import { useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { AnswerDetail } from "@/domain/entities/practice.entity";
import { practiceService } from "@/presentation/services/PracticeService";
import useAuth from "@/presentation/hooks/Auth/useAuth";

export default function useAnswerReview() {
  const { user } = useAuth();
  const [page, setPage] = useState(0);
  const [notice, setNotice] = useState<string | null>(null);
  const query = useQuery({
    queryKey: ["answer-review", user.id, page],
    queryFn: () => practiceService.answers(page),
    enabled: user.role === "ROLE_MODERATOR",
    retry: false,
    refetchOnWindowFocus: false,
  });
  const refresh = async () => {
    const result = await query.refetch();
    if (result.data) {
      const lastPage = Math.max(
        0,
        Math.ceil(result.data.total / result.data.pageSize) - 1,
      );
      setPage((current) => Math.min(current, lastPage));
    }
  };
  const mutation = useMutation({
    mutationFn: async ({
      item,
      action,
      answer,
    }: {
      item: AnswerDetail;
      action: "save" | "approve";
      answer?: FormData;
    }) => {
      if (action === "save" && answer)
        await practiceService.edit(item.id, answer);
      else if (action !== "save")
        await practiceService.review(item.id, item.updatedAt, action);
    },
    onMutate: () => setNotice(null),
    onSuccess: async (_, { action }) => {
      setNotice(
        action === "save"
          ? "Đã lưu đáp án. Bạn có thể kiểm tra lại trước khi duyệt."
          : "Đã duyệt đáp án. Điểm của các bài liên quan sẽ tự cập nhật.",
      );
      await refresh();
    },
  });
  const pageSize = query.data?.pageSize || 20;
  const total = query.data?.total || 0;
  const totalPages = Math.ceil(total / pageSize);
  const save = (item: AnswerDetail, answer: FormData) =>
    mutation.mutate({ item, action: "save", answer });
  const review = (item: AnswerDetail, action: "approve") =>
    mutation.mutate({ item, action });
  return {
    ...query,
    mutation,
    page,
    setPage,
    user,
    notice,
    pageSize,
    total,
    totalPages,
    save,
    review,
    refresh,
  };
}
