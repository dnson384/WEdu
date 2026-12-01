"use client";
import { useSearchParams } from "next/navigation";
import {
  AlertCircle,
  ChevronLeft,
  ChevronRight,
  History,
  LoaderCircle,
  RefreshCw,
} from "lucide-react";
import PracticeShell from "@/presentation/components/Exam/PracticeShell";
import AttemptHistoryCard from "@/presentation/components/Exam/AttemptHistoryCard";
import useAttemptHistory from "@/presentation/hooks/Exam/useAttemptHistory";
import { practiceError } from "@/presentation/hooks/Exam/usePractice";

export default function HistoryPage() {
  const search = useSearchParams();
  const examId = search.get("examId") || undefined;
  const query = useAttemptHistory(examId);
  return (
    <PracticeShell
      title="Lịch sử làm đề"
      wide
      backHref={examId ? `/exam/${examId}` : "/exam/all"}
      backLabel={examId ? "Quay lại đề thi" : "Danh sách đề"}
      titleAction={
        query.data && (
          <span className="rounded-full bg-blue-50 px-3 py-1.5 text-sm font-medium text-blue-700">
            {query.data.total} bài nộp
          </span>
        )
      }
    >
      {query.isPending && (
        <div
          role="status"
          className="flex items-center justify-center gap-3 rounded-2xl border border-gray-200/80 bg-white p-12 text-sm text-gray-500"
        >
          <LoaderCircle
            size={24}
            className="animate-spin text-blue-600"
            aria-hidden="true"
          />
          Đang tải lịch sử…
        </div>
      )}
      {query.error && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-red-100 bg-red-50 p-4 text-sm text-red-700"
        >
          <p className="flex items-center gap-2">
            <AlertCircle size={20} className="shrink-0" aria-hidden="true" />
            {practiceError(query.error)}
          </p>
          <button
            type="button"
            onClick={() => query.refetch()}
            disabled={query.isFetching}
            className="inline-flex items-center gap-2 rounded-lg border border-red-200 px-3 py-2 font-medium transition hover:bg-red-100 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-red-600 disabled:cursor-not-allowed disabled:opacity-50"
          >
            <RefreshCw
              size={16}
              className={query.isFetching ? "animate-spin" : undefined}
              aria-hidden="true"
            />
            Thử lại
          </button>
        </div>
      )}
      {query.data && !query.data.total && (
        <section className="rounded-2xl border border-gray-200/80 bg-white px-5 py-12 text-center shadow-sm">
          <History
            size={36}
            className="mx-auto mb-4 text-blue-500"
            aria-hidden="true"
          />
          <h2 className="font-semibold text-gray-900">Chưa có bài nộp</h2>
          <p className="mt-2 text-sm text-gray-500">
            {examId
              ? "Lịch sử của đề này sẽ xuất hiện sau khi bạn nộp bài."
              : "Các bài kiểm tra bạn đã nộp sẽ xuất hiện tại đây."}
          </p>
        </section>
      )}
      <div className="space-y-4">
        {query.data?.items.map((attempt) => (
          <AttemptHistoryCard key={attempt.id} attempt={attempt} />
        ))}
      </div>
      {!!query.data?.total && (
        <nav
          aria-label="Phân trang lịch sử làm đề"
          className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-gray-200/80 bg-white p-4 shadow-sm sm:p-5"
        >
          <button
            type="button"
            disabled={!query.canPrevious}
            onClick={query.previousPage}
            className="inline-flex items-center gap-2 rounded-xl border border-gray-200 px-3 py-2.5 text-sm font-medium text-gray-700 transition hover:bg-gray-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600 disabled:cursor-not-allowed disabled:opacity-40"
          >
            <ChevronLeft size={16} aria-hidden="true" />
            Trang trước
          </button>
          <span aria-live="polite" className="text-sm text-gray-500">
            Trang{" "}
            <span className="font-semibold text-gray-900">
              {query.page + 1}
            </span>{" "}
            / {query.totalPages}
          </span>
          <button
            type="button"
            disabled={!query.canNext}
            onClick={query.nextPage}
            className="inline-flex items-center gap-2 rounded-xl border border-gray-200 px-3 py-2.5 text-sm font-medium text-gray-700 transition hover:bg-gray-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600 disabled:cursor-not-allowed disabled:opacity-40"
          >
            Trang sau
            <ChevronRight size={16} aria-hidden="true" />
          </button>
        </nav>
      )}
    </PracticeShell>
  );
}
