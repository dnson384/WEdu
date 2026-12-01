"use client";

import { useState } from "react";
import {
  AlertCircle,
  Check,
  FileCheck2,
  LoaderCircle,
  Pencil,
} from "lucide-react";
import {
  AnswerDetail,
  practiceStatus,
} from "@/domain/entities/practice.entity";
import PracticeQuestion from "@/presentation/components/Exam/PracticeQuestion";
import AnswerView from "@/presentation/components/Exam/AnswerView";
import AnswerEditor from "@/presentation/components/Exam/AnswerEditor";

export default function AnswerReviewCard({
  item,
  order,
  busy,
  processingAction,
  onSave,
  onReview,
}: {
  item: AnswerDetail;
  order: number;
  busy: boolean;
  processingAction?: "save" | "approve";
  onSave: (item: AnswerDetail, answer: FormData) => void;
  onReview: (item: AnswerDetail, action: "approve") => void;
}) {
  const [editing, setEditing] = useState(false);
  const generating = ["QUEUED", "RUNNING"].includes(item.generationStatus);
  const needsAttention = item.status === "NEEDS_ATTENTION";
  const generationFailed = ["FAILED", "UNKNOWN"].includes(
    item.generationStatus,
  );
  return (
    <article
      className="overflow-hidden rounded-2xl border border-gray-200 bg-white shadow-sm"
      aria-label={`Đáp án câu hỏi ${order}`}
      aria-busy={!!processingAction}
    >
      <header className="flex flex-wrap items-center gap-2 border-b border-gray-100 px-5 py-4 text-xs sm:px-6">
        <span
          className={`rounded-full px-3 py-1 font-medium ${needsAttention ? "bg-red-50 text-red-700" : "bg-amber-50 text-amber-700"}`}
        >
          {practiceStatus(item.status)}
        </span>
        <span className="rounded-full bg-blue-50 px-3 py-1 text-blue-700">
          {item.question.type}
        </span>
        <span
          className={`inline-flex items-center gap-1.5 rounded-full px-3 py-1 ${generationFailed ? "bg-red-50 text-red-700" : "bg-gray-100 text-gray-600"}`}
        >
          {generating && (
            <LoaderCircle
              size={12}
              className="animate-spin"
              aria-hidden="true"
            />
          )}
          {practiceStatus(item.generationStatus)}
        </span>
      </header>
      <div className="space-y-6 p-5 sm:p-6">
        <div className="overflow-x-auto">
          <PracticeQuestion question={item.question} order={order} embedded />
        </div>
        {item.message && (
          <p
            role="status"
            className="flex items-start gap-2 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-900"
          >
            <AlertCircle
              size={18}
              className="mt-0.5 shrink-0"
              aria-hidden="true"
            />
            {item.message}
          </p>
        )}
        <div id={`answer-editor-${order}`}>
          {editing ? (
            <div className="border-t border-gray-100 pt-6">
              <AnswerEditor
                item={item}
                busy={busy}
                saving={processingAction === "save"}
                onSave={(answer) => onSave(item, answer)}
                onCancel={() => setEditing(false)}
              />
            </div>
          ) : (
            <section
              className="rounded-xl border border-blue-100 bg-blue-50/50 p-4 sm:p-5"
              aria-label="Đáp án và lời giải"
            >
              <h3 className="mb-3 flex items-center gap-2 text-sm font-semibold text-gray-900">
                <FileCheck2
                  size={18}
                  className="text-blue-600"
                  aria-hidden="true"
                />
                Đáp án và lời giải
              </h3>
              {item.answer ? (
                <AnswerView answer={item.answer} />
              ) : (
                <p className="text-sm leading-relaxed text-gray-500">
                  {generating
                    ? "Đáp án đang được chuẩn bị. Làm mới danh sách để cập nhật kết quả."
                    : "Chưa có đáp án. Bạn có thể nhập đáp án và lời giải bằng thao tác Chỉnh sửa."}
                </p>
              )}
            </section>
          )}
        </div>
      </div>
      <footer className="border-t border-gray-100 bg-gray-50/50 px-5 py-4 sm:px-6">
        <div className="flex flex-wrap gap-3">
          <button
            type="button"
            disabled={
              busy ||
              editing ||
              !item.answer ||
              item.generationStatus !== "READY"
            }
            onClick={() => onReview(item, "approve")}
            className="inline-flex items-center gap-2 rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-medium text-white transition hover:bg-blue-700 disabled:cursor-not-allowed disabled:opacity-40"
          >
            {processingAction === "approve" ? (
              <LoaderCircle
                size={16}
                className="animate-spin"
                aria-hidden="true"
              />
            ) : (
              <Check size={16} aria-hidden="true" />
            )}
            {processingAction === "approve" ? "Đang duyệt…" : "Duyệt đáp án"}
          </button>
          {!editing && (
            <button
              type="button"
              disabled={busy || generating}
              onClick={() => setEditing(true)}
              aria-expanded={editing}
              aria-controls={`answer-editor-${order}`}
              className="inline-flex items-center gap-2 rounded-xl border border-gray-200 bg-white px-4 py-2.5 text-sm font-medium text-gray-700 transition hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-40"
            >
              <Pencil size={16} aria-hidden="true" />
              Chỉnh sửa
            </button>
          )}
        </div>
        <p className="mt-3 text-xs leading-relaxed text-gray-500">
          {editing
            ? "Lưu hoặc hủy chỉnh sửa trước khi duyệt đáp án."
            : "Duyệt bản đáp án đã lưu. Điểm dự kiến của các bài liên quan sẽ tự cập nhật."}
        </p>
      </footer>
    </article>
  );
}
