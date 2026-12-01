"use client";
import { useMemo, useRef, useState, ChangeEvent, DragEvent } from "react";
import { StorageService } from "@/presentation/services/StorageService";
import {
  createUploadEntries,
  uploadQuestionBankFiles,
  QuestionBankUploadEntry,
} from "@/presentation/utils/questionBankUpload";

export default function useUploadToQuestionBank() {
  const storageService = useMemo(() => new StorageService(), []);
  const hiddenFileInput = useRef<HTMLInputElement | null>(null);
  const uploading = useRef(false);
  const [subject, setSubject] = useState("");
  const [batchSubject, setBatchSubject] = useState<string | null>(null);
  const [files, setFiles] = useState<QuestionBankUploadEntry[]>([]);
  const [isUploading, setIsUploading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [isDragging, setIsDragging] = useState(false);

  const addFiles = (selected: File[]) => {
    if (uploading.current) return;
    const entries = createUploadEntries(selected);
    setFiles((previous) => {
      const seen = new Set(previous.map((item) => item.identity));
      return [
        ...previous,
        ...entries.filter((item) => {
          if (seen.has(item.identity)) return false;
          seen.add(item.identity);
          return true;
        }),
      ];
    });
    setError(null);
  };
  const handleInputClick = () => {
    if (!uploading.current) hiddenFileInput.current?.click();
  };
  const onFileChange = (event: ChangeEvent<HTMLInputElement>) => {
    addFiles(Array.from(event.target.files || []));
    event.target.value = "";
  };
  const handleDragOver = (event: DragEvent<HTMLDivElement>) => {
    event.preventDefault();
    event.stopPropagation();
    if (!uploading.current) setIsDragging(true);
  };
  const handleDragLeave = (event: DragEvent<HTMLDivElement>) => {
    event.preventDefault();
    event.stopPropagation();
    setIsDragging(false);
  };
  const handleDrop = (event: DragEvent<HTMLDivElement>) => {
    event.preventDefault();
    event.stopPropagation();
    setIsDragging(false);
    addFiles(Array.from(event.dataTransfer.files));
  };
  const handleRemoveFile = (id: string) => {
    if (uploading.current) return;
    const remaining = files.filter((item) => item.id !== id);
    setFiles(remaining);
    if (!remaining.length) setBatchSubject(null);
  };
  const handleClearFiles = () => {
    if (uploading.current) return;
    setFiles([]);
    setBatchSubject(null);
    setError(null);
  };
  const handleSubmitUpload = async () => {
    if (uploading.current) return;
    const targetSubject = batchSubject || subject.trim();
    if (!targetSubject) {
      setError("Vui lòng nhập tên môn học!");
      return;
    }
    const pending = files.filter(
      (item) => item.status === "queued" || item.status === "error",
    );
    if (!pending.length) {
      setError(
        "Vui lòng chọn ít nhất một file DOCX hợp lệ chưa tải thành công.",
      );
      return;
    }
    uploading.current = true;
    setIsUploading(true);
    setIsDragging(false);
    setError(null);
    setBatchSubject(targetSubject);
    try {
      await uploadQuestionBankFiles(
        pending,
        async (file) => {
          const form = new FormData();
          form.append("file", file);
          return storageService.uploadFileToQuestionBank(targetSubject, form);
        },
        (id, status, message) => {
          setFiles((previous) =>
            previous.map((item) =>
              item.id === id ? { ...item, status, message } : item,
            ),
          );
        },
      );
    } finally {
      uploading.current = false;
      setIsUploading(false);
    }
  };
  const succeeded = files.filter((item) => item.status === "success").length;
  const failed = files.filter((item) => item.status === "error").length;
  const invalid = files.filter((item) => item.status === "invalid").length;
  const pendingCount = files.filter(
    (item) => item.status === "queued" || item.status === "error",
  ).length;
  return {
    hiddenFileInput,
    subject,
    setSubject,
    isSubjectLocked: batchSubject !== null,
    files,
    succeeded,
    failed,
    invalid,
    pendingCount,
    isUploading,
    error,
    isDragging,
    handleInputClick,
    onFileChange,
    handleDragOver,
    handleDragLeave,
    handleDrop,
    handleRemoveFile,
    handleClearFiles,
    handleSubmitUpload,
  };
}
