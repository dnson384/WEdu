import { isAxiosError } from "axios";

export type QuestionBankUploadStatus =
  "queued" | "invalid" | "uploading" | "success" | "error";
export interface QuestionBankUploadEntry {
  id: string;
  identity: string;
  file: File;
  status: QuestionBankUploadStatus;
  message: string | null;
}

export function createUploadEntries(files: File[]): QuestionBankUploadEntry[] {
  return files.map((file) => {
    let message: string | null = null;
    if (!file.name.toLowerCase().endsWith(".docx"))
      message = "Chỉ chấp nhận file Word (.docx).";
    else if (!file.size) message = "Không thể tải lên file rỗng.";
    else if (file.size > 50 * 1024 * 1024)
      message = "Dung lượng tối đa 50 MiB/file.";
    return {
      id: crypto.randomUUID(),
      identity: JSON.stringify([
        file.name,
        file.size,
        file.lastModified,
        file.type,
      ]),
      file,
      status: message ? "invalid" : "queued",
      message,
    };
  });
}

export async function uploadQuestionBankFiles(
  entries: QuestionBankUploadEntry[],
  upload: (file: File) => Promise<string>,
  update: (
    id: string,
    status: QuestionBankUploadStatus,
    message: string | null,
  ) => void,
) {
  for (const entry of entries) {
    if (entry.status !== "queued" && entry.status !== "error") continue;
    update(entry.id, "uploading", null);
    try {
      const key = await upload(entry.file);
      if (!key) throw new Error("Dịch vụ chưa xác nhận tải file thành công.");
      update(entry.id, "success", "Đã tải lên, đang chờ kiểm duyệt.");
    } catch (error) {
      const message = isAxiosError<{ message?: string }>(error)
        ? error.response?.data?.message ||
          "Chưa xác nhận tải lên. Bạn có thể thử lại; nếu máy chủ đã nhận file, có thể tạo thêm một bản."
        : error instanceof Error
          ? error.message
          : "Không thể tải lên file. Vui lòng thử lại.";
      update(entry.id, "error", message);
    }
  }
}
