"use client";

import {
  AlertCircle,
  ClipboardCheck,
  FileCheck2,
  RefreshCw,
} from "lucide-react";
import AnswerReviewCard from "@/presentation/components/Moderator/AnswerReviewCard";
import useAnswerReview from "@/presentation/hooks/Moderator/useAnswerReview";
import { practiceError } from "@/presentation/hooks/Exam/usePractice";

export default function AnswerReviewPage() {
  const query = useAnswerReview();
  const disabled = query.isFetching || query.mutation.isPending;
  return (
    <div className="mx-auto max-w-6xl">
      <header className="mb-8 flex flex-wrap items-start justify-between gap-4">
        <div>
          <p className="mb-2 text-sm font-medium text-blue-600">
            Không gian kiểm duyệt
          </p>
          <h1 className="text-2xl font-bold text-gray-900 sm:text-3xl">
            Duyệt đáp án câu hỏi
          </h1>
          <p className="mt-3 text-gray-500">
            Kiểm tra đáp án và lời giải, chỉnh sửa trước khi xác nhận để chấm
            bài chính thức.
          </p>
        </div>
        <button
          type="button"
          onClick={query.refresh}
          disabled={disabled}
          className="inline-flex items-center gap-2 rounded-xl border border-gray-200 bg-white px-4 py-2.5 text-sm font-medium text-gray-700 transition hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-50"
        >
          <RefreshCw
            size={16}
            className={query.isFetching ? "animate-spin" : undefined}
            aria-hidden="true"
          />
          Làm mới
        </button>
      </header>

      <p className="mb-6 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm leading-relaxed text-amber-900">
        Kiểm tra nội dung câu hỏi, đáp án và lời giải trước khi duyệt. Điểm dự
        kiến của các bài liên quan sẽ tự cập nhật sau khi đáp án được xác nhận.
      </p>
      {query.notice && (
        <p
          role="status"
          className="mb-5 rounded-xl border border-green-100 bg-green-50 p-4 text-sm text-green-800"
        >
          {query.notice}
        </p>
      )}
      {query.mutation.error && (
        <p
          role="alert"
          className="mb-5 flex items-start gap-2 rounded-xl border border-red-100 bg-red-50 p-4 text-sm text-red-700"
        >
          <AlertCircle
            size={18}
            className="mt-0.5 shrink-0"
            aria-hidden="true"
          />
          {practiceError(query.mutation.error)}
        </p>
      )}

      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <h2 className="flex items-center gap-2 font-semibold text-gray-900">
          <ClipboardCheck
            size={20}
            className="text-blue-600"
            aria-hidden="true"
          />
          Đáp án cần kiểm duyệt
          <span className="rounded-full bg-blue-100 px-2.5 py-1 text-xs text-blue-700">
            {query.isPending || query.isError ? "…" : query.total}
          </span>
        </h2>
        <span className="text-sm text-gray-500">
          {query.pageSize} đáp án/trang
        </span>
      </div>

      <div className="space-y-5" aria-busy={query.isFetching}>
        {query.isError ? (
          <div
            role="alert"
            className="rounded-2xl border border-red-100 bg-red-50 p-8 text-center"
          >
            <AlertCircle
              size={32}
              className="mx-auto mb-3 text-red-500"
              aria-hidden="true"
            />
            <p className="text-sm text-red-700">{practiceError(query.error)}</p>
            <button
              type="button"
              onClick={query.refresh}
              disabled={disabled}
              className="mt-4 text-sm font-medium text-blue-600 underline disabled:opacity-50"
            >
              Thử lại
            </button>
          </div>
        ) : query.isPending ? (
          <div
            role="status"
            className="rounded-2xl border border-gray-200 bg-white p-12 text-center text-gray-500"
          >
            <RefreshCw
              size={28}
              className="mx-auto mb-3 animate-spin text-blue-600"
              aria-hidden="true"
            />
            Đang tải đáp án chờ kiểm duyệt…
          </div>
        ) : !query.data?.items.length ? (
          <div className="rounded-2xl border border-gray-200 bg-white px-6 py-16 text-center">
            <FileCheck2
              size={40}
              className="mx-auto mb-4 text-gray-300"
              aria-hidden="true"
            />
            <h3 className="font-semibold text-gray-900">
              Không có đáp án chờ xử lý
            </h3>
            <p className="mt-2 text-sm text-gray-500">
              Đáp án mới sẽ xuất hiện khi có bài làm cần chấm. Bạn có thể làm
              mới danh sách để kiểm tra.
            </p>
          </div>
        ) : (
          query.data.items.map((item, index) => (
            <AnswerReviewCard
              key={`${item.id}:${item.updatedAt}`}
              item={item}
              order={query.page * query.pageSize + index + 1}
              busy={query.mutation.isPending}
              processingAction={
                query.mutation.isPending &&
                query.mutation.variables?.item.id === item.id
                  ? query.mutation.variables.action
                  : undefined
              }
              onSave={query.save}
              onReview={query.review}
            />
          ))
        )}
      </div>

      <nav
        aria-label="Phân trang đáp án"
        className="mt-6 flex flex-wrap items-center justify-between gap-4 text-sm text-gray-600"
      >
        <span>
          {!query.isPending && !query.isError
            ? `${query.total} đáp án · Tối đa ${query.pageSize} đáp án/trang${query.totalPages > 0 ? ` · Trang ${query.page + 1}/${query.totalPages}` : ""}`
            : `${query.pageSize} đáp án/trang`}
        </span>
        <div className="flex gap-3">
          <button
            type="button"
            onClick={() => query.setPage((page) => page - 1)}
            disabled={query.page === 0 || disabled}
            className="rounded-xl border border-gray-200 bg-white px-4 py-2 transition hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-40"
          >
            Trang trước
          </button>
          <button
            type="button"
            onClick={() => query.setPage((page) => page + 1)}
            disabled={
              disabled || query.isError || query.page + 1 >= query.totalPages
            }
            className="rounded-xl border border-gray-200 bg-white px-4 py-2 transition hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-40"
          >
            Trang sau
          </button>
        </div>
      </nav>
    </div>
  );
}
