"use client";
import Link from "next/link";
import {
  AlertCircle,
  ArrowRight,
  BookOpenCheck,
  History,
  LoaderCircle,
} from "lucide-react";
import usePracticeEntry from "@/presentation/hooks/Exam/usePracticeEntry";
import { practiceError } from "@/presentation/hooks/Exam/usePractice";
import PracticeStartDialog from "./PracticeStartDialog";

export default function PracticeEntry({ examId }: { examId: string }) {
  const query = usePracticeEntry(examId);
  if (!query.isTeacher) return null;
  return (
    <section
      aria-label="Làm đề kiểm tra"
      className="space-y-4 rounded-2xl border border-gray-200/80 bg-white p-5 shadow-sm"
    >
      <div>
        <div className="mb-3 flex h-11 w-11 items-center justify-center rounded-xl bg-blue-50 text-blue-600">
          <BookOpenCheck size={23} aria-hidden="true" />
        </div>
        <h2 className="font-semibold text-gray-900">Làm đề kiểm tra</h2>
        <p className="mt-1 text-sm leading-relaxed text-gray-500">
          Làm bài và xem điểm, đáp án sau khi nộp.
        </p>
      </div>
      {query.isPending && (
        <p
          role="status"
          className="flex items-center gap-2 rounded-xl bg-blue-50 p-3 text-sm text-blue-700"
        >
          <LoaderCircle
            size={18}
            className="shrink-0 animate-spin"
            aria-hidden="true"
          />
          Đang kiểm tra điều kiện làm đề…
        </p>
      )}
      {query.error && (
        <div
          role="alert"
          className="flex items-start gap-2 rounded-xl border border-red-100 bg-red-50 p-3 text-sm text-red-700"
        >
          <AlertCircle
            size={18}
            className="mt-0.5 shrink-0"
            aria-hidden="true"
          />
          <div>
            {practiceError(query.error)}{" "}
            <button
              type="button"
              onClick={() => query.refetch()}
              disabled={query.isFetching}
              className="font-medium underline underline-offset-2 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-red-600 disabled:cursor-not-allowed disabled:opacity-50"
            >
              {query.isFetching ? "Đang thử lại…" : "Thử lại"}
            </button>
          </div>
        </div>
      )}
      {!!query.data?.reasons.length && (
        <div className="rounded-xl border border-amber-200 bg-amber-50 p-3 text-sm text-amber-900">
          <p className="flex items-center gap-2 font-medium">
            <AlertCircle size={18} className="shrink-0" aria-hidden="true" />
            Chưa thể làm bài
          </p>
          <ul className="mt-2 list-disc space-y-2 pl-5">
            {query.data.reasons.map((reason) => (
              <li key={reason}>{reason}</li>
            ))}
          </ul>
        </div>
      )}
      {query.data && !query.data.reasons.length ? (
        <button
          type="button"
          onClick={query.openConfirmation}
          className="flex w-full items-center justify-center gap-2 rounded-xl bg-blue-600 px-4 py-3 text-sm font-semibold text-white transition hover:bg-blue-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600"
        >
          Làm đề
          <ArrowRight size={18} aria-hidden="true" />
        </button>
      ) : (
        <button
          type="button"
          className="w-full cursor-not-allowed rounded-xl bg-gray-100 px-4 py-3 text-sm font-semibold text-gray-400"
          disabled
        >
          Làm đề
        </button>
      )}
      <Link
        className="flex w-full items-center justify-center gap-2 rounded-xl border border-blue-200 bg-white px-4 py-3 text-sm font-medium text-blue-600 transition hover:bg-blue-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600"
        href={`/exam/attempts?examId=${encodeURIComponent(examId)}`}
      >
        <History size={18} className="shrink-0" aria-hidden="true" />
        Lịch sử làm đề này
      </Link>
      {query.confirmationOpen && (
        <PracticeStartDialog
          onConfirm={query.confirmStart}
          onCancel={query.closeConfirmation}
        />
      )}
    </section>
  );
}
