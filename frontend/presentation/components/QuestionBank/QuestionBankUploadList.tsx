import {
  QuestionBankUploadEntry,
  QuestionBankUploadStatus,
} from "@/presentation/utils/questionBankUpload";

const labels: Record<QuestionBankUploadStatus, string> = {
  queued: "Chờ tải lên",
  invalid: "Không hợp lệ",
  uploading: "Đang tải lên…",
  success: "Thành công",
  error: "Tải lên thất bại",
};

export default function QuestionBankUploadList({
  files,
  disabled,
  onRemove,
  onClear,
}: {
  files: QuestionBankUploadEntry[];
  disabled: boolean;
  onRemove: (id: string) => void;
  onClear: () => void;
}) {
  if (!files.length) return null;
  return (
    <section className="space-y-3" aria-label="Danh sách file đã chọn">
      <div className="flex justify-between items-center">
        <h2 className="font-semibold text-gray-800">
          Đã chọn {files.length} file
        </h2>
        <button
          type="button"
          disabled={disabled}
          onClick={onClear}
          className="text-sm text-gray-600 underline disabled:opacity-40"
        >
          Xóa danh sách
        </button>
      </div>
      <ul className="space-y-2">
        {files.map((item) => (
          <li
            key={item.id}
            className="flex items-start gap-3 rounded-lg border border-gray-200 bg-gray-50 p-3"
          >
            <div className="min-w-0 flex-1">
              <p className="font-medium text-sm break-all">{item.file.name}</p>
              <p className="text-xs text-gray-500">
                {(item.file.size / 1024 / 1024).toLocaleString("vi-VN", {
                  maximumFractionDigits: 2,
                })}{" "}
                MiB
              </p>
              <p
                className={`text-sm mt-1 ${item.status === "success" ? "text-green-700" : item.status === "error" || item.status === "invalid" ? "text-red-700" : "text-gray-600"}`}
              >
                {labels[item.status]}
                {item.message ? ` — ${item.message}` : ""}
              </p>
            </div>
            <button
              type="button"
              disabled={disabled}
              onClick={() => onRemove(item.id)}
              aria-label={`Xóa ${item.file.name} khỏi danh sách`}
              className="text-sm text-gray-500 hover:text-red-700 disabled:opacity-40"
            >
              Xóa
            </button>
          </li>
        ))}
      </ul>
    </section>
  );
}
