"use client";
import { AnswerDetail } from "@/domain/entities/practice.entity";
import QuestionContentEditor from "@/presentation/components/Moderator/QuestionContentEditor";
import useAnswerEditor from "@/presentation/hooks/Moderator/useAnswerEditor";
import { LoaderCircle, Save, X } from "lucide-react";

const inputClassName =
  "mt-2 block w-full rounded-xl border border-gray-200 bg-white px-3 py-2.5 text-sm text-gray-900 outline-none transition focus:border-blue-500 focus:ring-2 focus:ring-blue-500/20 disabled:bg-gray-50 disabled:text-gray-500";

export default function AnswerEditor({
  item,
  busy,
  saving = busy,
  onSave,
  onCancel,
}: {
  item: AnswerDetail;
  busy: boolean;
  saving?: boolean;
  onSave: (answer: FormData) => void;
  onCancel?: () => void;
}) {
  const locked = busy || ["QUEUED", "RUNNING"].includes(item.generationStatus);
  const form = useAnswerEditor(item, locked);
  return (
    <fieldset disabled={locked} className="min-w-0 space-y-5">
      <legend className="mb-4 font-semibold text-gray-900">
        Chỉnh sửa đáp án
      </legend>
      {item.question.type === "Nhiều lựa chọn" && (
        <label className="block text-sm font-medium text-gray-700 sm:max-w-xs">
          Phương án đúng
          <select
            className={inputClassName}
            value={form.choice}
            onChange={(e) => form.setChoice(Number(e.target.value))}
          >
            {item.question.options.map((_, i) => (
              <option key={i} value={i}>
                {String.fromCharCode(65 + i)}
              </option>
            ))}
          </select>
        </label>
      )}
      {item.question.type === "Đúng sai" && (
        <div className="grid grid-cols-2 gap-4 sm:grid-cols-4">
          {form.statements.map((value, i) => (
            <label key={i} className="text-sm font-medium text-gray-700">
              Mệnh đề {String.fromCharCode(97 + i)}
              <select
                className={inputClassName}
                value={String(value)}
                onChange={(e) =>
                  form.setStatements((values) =>
                    values.map((v, j) =>
                      j === i ? e.target.value === "true" : v,
                    ),
                  )
                }
              >
                <option value="true">Đúng</option>
                <option value="false">Sai</option>
              </select>
            </label>
          ))}
        </div>
      )}
      {item.question.type === "Trả lời ngắn" && (
        <div className="space-y-3">
          <label className="flex items-center gap-2 text-sm font-medium text-gray-700">
            <input
              type="checkbox"
              className="h-4 w-4 rounded accent-blue-600"
              checked={form.numeric}
              onChange={(e) => form.setNumeric(e.target.checked)}
            />
            Đáp án là số
          </label>
          {form.numeric ? (
            <div className="grid gap-3 sm:grid-cols-3">
              <label className="text-sm font-medium text-gray-700">
                Giá trị
                <input
                  className={inputClassName}
                  value={form.value}
                  onChange={(e) => form.setValue(e.target.value)}
                />
              </label>
              <label className="text-sm font-medium text-gray-700">
                Sai số tuyệt đối
                <input
                  className={inputClassName}
                  value={form.tolerance}
                  onChange={(e) => form.setTolerance(e.target.value)}
                />
              </label>
              <label className="text-sm font-medium text-gray-700">
                Đơn vị bắt buộc (có thể trống)
                <input
                  className={inputClassName}
                  value={form.unit}
                  onChange={(e) => form.setUnit(e.target.value)}
                />
              </label>
            </div>
          ) : (
            <label className="block text-sm font-medium text-gray-700">
              Các đáp án chấp nhận (mỗi dòng một đáp án)
              <textarea
                className={inputClassName}
                rows={3}
                value={form.accepted}
                onChange={(e) => form.setAccepted(e.target.value)}
              />
            </label>
          )}
        </div>
      )}
      <QuestionContentEditor
        label="Nội dung đáp án / lời giải"
        content={form.editor.contents.content}
        disabled={locked}
        onTemplate={(value) => form.editor.setTemplate("content", value)}
        onMath={(key, value) => form.editor.setMath("content", key, value)}
        onDescription={(key, value) =>
          form.editor.setDescription("content", key, value)
        }
        onImage={(key, file) => form.editor.selectImage("content", key, file)}
        onInsert={(kind) => form.editor.insertReference("content", kind)}
      />
      {form.error && (
        <p
          role="alert"
          className="rounded-xl border border-red-100 bg-red-50 p-3 text-sm text-red-700"
        >
          {form.error}
        </p>
      )}
      <div className="flex flex-wrap gap-3">
        <button
          type="button"
          className="inline-flex items-center gap-2 rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-medium text-white transition hover:bg-blue-700 disabled:cursor-not-allowed disabled:opacity-40"
          onClick={() => {
            const value = form.answer();
            if (value) onSave(value);
          }}
        >
          {saving ? (
            <LoaderCircle
              size={16}
              className="animate-spin"
              aria-hidden="true"
            />
          ) : (
            <Save size={16} aria-hidden="true" />
          )}
          {saving ? "Đang lưu…" : "Lưu đáp án"}
        </button>
        {onCancel && (
          <button
            type="button"
            onClick={onCancel}
            className="inline-flex items-center gap-2 rounded-xl border border-gray-200 bg-white px-4 py-2.5 text-sm font-medium text-gray-700 transition hover:bg-gray-50 disabled:opacity-40"
          >
            <X size={16} aria-hidden="true" />
            Hủy chỉnh sửa
          </button>
        )}
      </div>
    </fieldset>
  );
}
