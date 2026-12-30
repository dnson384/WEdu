import { DraftEntity } from "@/domain/entities/draft.entity";
import { DraftService } from "@/presentation/services/DraftService";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { AxiosError } from "axios";
import { usePathname, useRouter } from "next/navigation";
import { ChangeEvent, useEffect, useMemo, useState } from "react";

export default function useAlreadyStructure() {
  const router = useRouter();
  const queryClient = useQueryClient();
  const pathname = usePathname();

  const draftService = useMemo(() => new DraftService(), []);

  const draftId = pathname.split("/")[pathname.split("/").length - 1];

  const initialDraftEntity: DraftEntity = {
    id: "",
    examName: "",
    questionsCount: 0,
    questionTypes: [],
    chapters: [],
  };

  const { data, error, isLoading } = useQuery<DraftEntity, AxiosError<unknown>>(
    {
      queryKey: ["draft", draftId],
      queryFn: () => draftService.get(draftId),
      staleTime: 1000 * 60 * 5,
      retry: false,
      refetchOnMount: true,
      refetchOnWindowFocus: false,
      enabled: !!draftId,
    },
  );

  const draft = data ?? initialDraftEntity;

  const [examName, setExamName] = useState<string>("");
  const [questionsCount, setQuestionsCount] = useState<number>(0);

  useEffect(() => {
    if (draft) {
      setExamName(draft.examName);
      setQuestionsCount(draft.questionsCount);
    }
  }, [draft]);

  useEffect(() => {
    if (error && error.status === 404) {
      router.replace("/generate");
    }
  }, [error, router]);

  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const handleExamNameChange = (e: ChangeEvent<HTMLInputElement>) => {
    const value = e.target.value;
    setExamName(value);
  };

  const handleQuestionsCountChange = (e: ChangeEvent<HTMLInputElement>) => {
    const value = e.target.value;
    setQuestionsCount(Number(value));
  };

  const handleContinueClick = async () => {
    if (examName.trim().length === 0) {
      setErrorMessage("Phải có tên bài kiểm tra");
      return;
    }

    if (!Number.isInteger(questionsCount) || questionsCount < 3) {
      setErrorMessage("Phải có ít nhất 3 lệnh hỏi");
      return;
    }

    if (questionsCount > 100) {
      setErrorMessage("Tối đa 100 lệnh hỏi");
      return;
    }

    if (
      draft.questionsCount < 3 ||
      draft.questionsCount > 100 ||
      draft.questionTypes.join("|") !==
        ["Nhiều lựa chọn", "Đúng sai", "Trả lời ngắn"].join("|")
    ) {
      setErrorMessage(
        "Nháp cũ không hợp lệ (từ 3 đến 100 lệnh hỏi). Vui lòng tạo đề mới từ cấu hình.",
      );
      return;
    }

    if (draftId) {
      router.push(`${pathname}/chapter`);
    }
  };

  const [isSubmitted, setIsSubmitted] = useState<boolean>(false);

  const handleDeleteClick = async () => {
    if (isSubmitted) return;

    setIsSubmitted(true);

    try {
      const response = await draftService.delete(draftId);

      if (response) {
        await queryClient.invalidateQueries({ queryKey: ["all-draft"] });
        router.replace("/generate");
      }
    } catch (error) {
      console.error("Lỗi khi xóa bản nháp", error);
    } finally {
      setIsSubmitted(false);
    }
  };

  useEffect(() => {
    const timer = setTimeout(() => {
      if (error !== null) {
        setErrorMessage(null);
      }
    }, 3000);

    return () => clearTimeout(timer);
  }, [error]);

  return {
    isLoading,
    examName,
    questionsCount,
    errorMessage,
    handleExamNameChange,
    handleQuestionsCountChange,
    handleDeleteClick,
    handleContinueClick,
  };
}
