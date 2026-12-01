import Link from "next/link";
import { ArrowRight, BookOpenCheck, Clock3 } from "lucide-react";
import {
  AttemptSummary,
  practiceStatus,
} from "@/domain/entities/practice.entity";
import { formatPracticePoints } from "@/presentation/utils/attemptResult";

export default function AttemptHistoryCard({
  attempt,
}: {
  attempt: AttemptSummary;
}) {
  return (
    <article className="flex flex-col gap-5 rounded-2xl border border-gray-200/80 bg-white p-5 shadow-sm sm:flex-row sm:items-center sm:justify-between sm:p-6">
      <div className="flex min-w-0 items-start gap-4">
        <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-blue-50 text-blue-600">
          <BookOpenCheck size={23} aria-hidden="true" />
        </div>
        <div className="min-w-0 space-y-3">
          <h2 className="break-words text-lg font-semibold text-gray-900">
            {attempt.examName}
          </h2>
          <p className="flex items-start gap-2 text-sm text-gray-500">
            <Clock3 size={16} className="mt-0.5 shrink-0" aria-hidden="true" />
            <time dateTime={attempt.submittedAt}>
              {new Date(attempt.submittedAt).toLocaleString("vi-VN")}
            </time>
          </p>
          <span
            className={`inline-flex rounded-full px-3 py-1 text-xs font-semibold ${attempt.status === "OFFICIAL" ? "bg-emerald-50 text-emerald-700" : attempt.status === "PROVISIONAL" ? "bg-amber-50 text-amber-800" : "bg-gray-100 text-gray-600"}`}
          >
            {practiceStatus(attempt.status)}
          </span>
        </div>
      </div>
      <div className="flex shrink-0 flex-wrap items-center justify-between gap-4 border-t border-gray-100 pt-4 sm:flex-col sm:items-end sm:border-0 sm:pt-0">
        <p className="text-sm text-gray-500">
          {attempt.total !== null ? (
            <>
              <span className="text-2xl font-bold tabular-nums text-gray-900">
                {formatPracticePoints(attempt.total)}
              </span>
              <span className="ml-1">/10 điểm</span>
            </>
          ) : (
            "Chưa có điểm"
          )}
        </p>
        <Link
          href={`/exam/attempts/${attempt.id}`}
          aria-label={`Xem kết quả: ${attempt.examName}`}
          className="inline-flex items-center justify-center gap-2 rounded-xl border border-blue-200 px-4 py-2.5 text-sm font-medium text-blue-600 transition hover:bg-blue-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600"
        >
          Xem kết quả <ArrowRight size={16} aria-hidden="true" />
        </Link>
      </div>
    </article>
  );
}
