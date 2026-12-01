"use client";
import Link from "next/link";
import { useParams } from "next/navigation";
import {
  AlertCircle,
  ArrowRight,
  BookOpenCheck,
  Clock3,
  History,
  RefreshCw,
} from "lucide-react";
import Loader from "@/presentation/components/layout/Loader";
import PracticeShell from "@/presentation/components/Exam/PracticeShell";
import AttemptResultQuestion from "@/presentation/components/Exam/AttemptResultQuestion";
import AttemptResultTracker from "@/presentation/components/Exam/AttemptResultTracker";
import useAttemptResult from "@/presentation/hooks/Exam/useAttemptResult";
import { practiceError } from "@/presentation/hooks/Exam/usePractice";
import { practiceStatus } from "@/domain/entities/practice.entity";
import { practiceQuestionAnchor } from "@/presentation/utils/practiceProgress";
import { formatPracticePoints } from "@/presentation/utils/attemptResult";

export default function ResultPage() {
  const { attemptId } = useParams<{ attemptId: string }>();
  const query = useAttemptResult(attemptId);
  const attempt = query.data;
  if (query.retry.isPending)
    return (
      <Loader
        message="Đang hoàn tất đáp án và chấm điểm…"
        description="Hệ thống đang lấy đáp án đã có và tạo đáp án còn thiếu bằng AI. Vui lòng giữ trang mở đến khi có kết quả."
      />
    );
  return (
    <PracticeShell
      title={attempt ? `Kết quả — ${attempt.examName}` : "Kết quả làm bài"}
      wide
    >
      {query.isPending && <Loader message="Đang tải điểm và đáp án…" />}
      {query.error && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-red-100 bg-red-50 p-4 text-sm text-red-700"
        >
          <p className="flex items-start gap-2">
            <AlertCircle size={18} className="shrink-0" aria-hidden="true" />
            {practiceError(query.error)}
          </p>
          <button
            type="button"
            onClick={() => query.refetch()}
            disabled={query.isFetching}
            className="font-medium underline disabled:opacity-50"
          >
            Thử lại
          </button>
        </div>
      )}
      {attempt && (
        <>
          <section
            className="rounded-2xl border border-gray-200/80 bg-white p-5 shadow-sm sm:p-7"
            aria-label="Tổng quan kết quả"
          >
            <div className="flex flex-col gap-5 sm:flex-row sm:items-start sm:justify-between">
              <div>
                <p className="flex items-center gap-2 text-sm font-medium text-blue-600">
                  <BookOpenCheck size={18} aria-hidden="true" />
                  Kết quả bài kiểm tra
                </p>
                <h2 className="mt-3 flex items-baseline gap-2">
                  <span className="text-5xl font-bold tracking-tight text-gray-900">
                    {attempt.result
                      ? formatPracticePoints(attempt.result.total)
                      : "—"}
                  </span>
                  <span className="text-xl font-medium text-gray-400">
                    / 10 điểm
                  </span>
                </h2>
                <p className="mt-3 flex items-center gap-2 text-sm text-gray-500">
                  <Clock3 size={16} aria-hidden="true" />
                  Nộp lúc{" "}
                  {new Date(attempt.submittedAt).toLocaleString("vi-VN")}
                </p>
              </div>
              <div className="flex flex-wrap items-center gap-3">
                <span
                  className={`rounded-full px-3 py-1.5 text-xs font-semibold ${attempt.status === "OFFICIAL" ? "bg-emerald-50 text-emerald-700" : "bg-amber-50 text-amber-800"}`}
                >
                  {practiceStatus(attempt.status)}
                </span>
                <button
                  type="button"
                  onClick={() => query.refetch()}
                  disabled={query.isFetching}
                  className="inline-flex items-center gap-2 rounded-xl border border-gray-200 px-3 py-2 text-sm font-medium text-gray-700 transition hover:bg-gray-50 disabled:opacity-50"
                >
                  <RefreshCw
                    size={16}
                    className={query.isFetching ? "animate-spin" : undefined}
                    aria-hidden="true"
                  />
                  Làm mới
                </button>
              </div>
            </div>
            {attempt.status === "PROVISIONAL" && (
              <p className="mt-5 rounded-xl border border-amber-100 bg-amber-50 p-4 text-sm leading-relaxed text-amber-900">
                Có đáp án chưa duyệt. Điểm và màu kết quả hiện tại mang tính dự
                kiến, sẽ tự cập nhật sau khi moderator xác nhận đáp án.
              </p>
            )}
            {attempt.message && (
              <p className="mt-4 rounded-xl border border-blue-100 bg-blue-50 p-4 text-sm leading-relaxed text-blue-800">
                {attempt.message}
              </p>
            )}
            {query.retry.error && (
              <p
                role="alert"
                className="mt-4 rounded-xl border border-red-100 bg-red-50 p-4 text-sm text-red-700"
              >
                {practiceError(query.retry.error)}
              </p>
            )}
            <div className="mt-5 flex flex-wrap gap-3 border-t border-gray-100 pt-5">
              {["WAITING_ANSWERS", "PROCESSING"].includes(attempt.status) &&
                query.user.accountType === "PLUS" && (
                  <button
                    type="button"
                    onClick={query.retryAnswers}
                    className="inline-flex items-center gap-2 rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-medium text-white transition hover:bg-blue-700"
                  >
                    <RefreshCw size={16} aria-hidden="true" />
                    Thử hoàn tất đáp án và chấm điểm
                  </button>
                )}
              <Link
                href={`/exam/${attempt.examId}/practice`}
                className="inline-flex items-center gap-2 rounded-xl border border-blue-200 bg-blue-50 px-4 py-2.5 text-sm font-medium text-blue-700 transition hover:bg-blue-100"
              >
                Làm lại đề
                <ArrowRight size={16} aria-hidden="true" />
              </Link>
              <Link
                href="/exam/attempts"
                className="inline-flex items-center gap-2 rounded-xl border border-gray-200 px-4 py-2.5 text-sm font-medium text-gray-700 transition hover:bg-gray-50"
              >
                <History size={16} aria-hidden="true" />
                Lịch sử làm đề
              </Link>
            </div>
          </section>
          <div className="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_19rem]">
            <aside className="xl:sticky xl:top-24 xl:col-start-2 xl:row-start-1">
              <AttemptResultTracker
                summary={query.summary}
                activeId={query.activeId}
                onNavigate={query.goToQuestion}
              />
            </aside>
            <div className="min-w-0 space-y-6 xl:col-start-1 xl:row-start-1">
              {query.summary.sections.map((section) => (
                <section
                  key={section.type}
                  className="space-y-4"
                  aria-labelledby={`result-section-${section.order}`}
                >
                  <header className="border-b border-blue-100 pb-3">
                    <h2
                      id={`result-section-${section.order}`}
                      className="text-xl font-semibold text-gray-900"
                    >
                      Phần {section.order}. {section.type}
                    </h2>
                  </header>
                  {section.questions.map((item) => (
                    <div
                      key={item.question.id}
                      id={practiceQuestionAnchor(item.question.id)}
                      tabIndex={-1}
                      className="scroll-mt-28 rounded-2xl focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-blue-500"
                    >
                      <AttemptResultQuestion item={item} />
                    </div>
                  ))}
                </section>
              ))}
              {!!attempt.history.length && (
                <details className="rounded-2xl border border-gray-200/80 bg-white p-5 shadow-sm">
                  <summary className="cursor-pointer text-sm font-semibold text-gray-900">
                    Lịch sử cập nhật điểm ({attempt.history.length})
                  </summary>
                  <div className="mt-4 space-y-3">
                    {attempt.history.map((result, index) => (
                      <div
                        key={index}
                        className="flex flex-wrap items-center justify-between gap-2 rounded-xl bg-gray-50 p-3 text-sm"
                      >
                        <div>
                          <p className="font-medium text-gray-700">
                            {practiceStatus(result.status)}
                          </p>
                          <p className="mt-1 text-xs text-gray-500">
                            {new Date(result.gradedAt).toLocaleString("vi-VN")}
                          </p>
                        </div>
                        <span className="font-semibold text-gray-900">
                          {formatPracticePoints(result.total)}/10
                        </span>
                      </div>
                    ))}
                  </div>
                </details>
              )}
            </div>
          </div>
        </>
      )}
    </PracticeShell>
  );
}
