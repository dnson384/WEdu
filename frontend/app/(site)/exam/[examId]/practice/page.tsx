"use client";
import { useParams } from "next/navigation";
import Link from "next/link";
import {
  AlertCircle,
  ArrowRight,
  CheckCircle2,
  LoaderCircle,
  Send,
} from "lucide-react";
import Loader from "@/presentation/components/layout/Loader";
import PracticeShell from "@/presentation/components/Exam/PracticeShell";
import PracticeStartDialog from "@/presentation/components/Exam/PracticeStartDialog";
import PracticeQuestion from "@/presentation/components/Exam/PracticeQuestion";
import PracticeQuestionTracker from "@/presentation/components/Exam/PracticeQuestionTracker";
import { practiceQuestionAnchor } from "@/presentation/utils/practiceProgress";
import usePractice, {
  practiceError,
} from "@/presentation/hooks/Exam/usePractice";

export default function PracticePage() {
  const { examId } = useParams<{ examId: string }>();
  const practice = usePractice(examId);
  const progress = practice.progress;
  if (practice.isSubmitting)
    return (
      <Loader
        message="Đang lấy đáp án và chấm điểm…"
        description="Đáp án còn thiếu sẽ được tạo bằng AI. Vui lòng giữ trang mở; kết quả sẽ hiển thị khi hoàn tất."
      />
    );
  return (
    <PracticeShell
      title={practice.data?.name || "Làm đề kiểm tra"}
      wide
      backHref={`/exam/${examId}`}
      backLabel="Quay lại đề thi"
    >
      {practice.isPending && (
        <div
          role="status"
          className="flex items-center justify-center gap-3 rounded-2xl border border-gray-200 bg-white p-12 text-gray-500"
        >
          <LoaderCircle
            size={24}
            className="animate-spin text-blue-600"
            aria-hidden="true"
          />
          Đang tải đề kiểm tra…
        </div>
      )}
      {practice.error && (
        <p
          role="alert"
          className="flex items-start gap-3 rounded-xl border border-red-100 bg-red-50 p-4 text-sm text-red-700"
        >
          <AlertCircle size={20} className="shrink-0" aria-hidden="true" />
          {practiceError(practice.error)}
        </p>
      )}
      {!!practice.data?.reasons.length && (
        <section className="rounded-2xl border border-amber-200 bg-amber-50 p-5 text-amber-900">
          <h2 className="mb-3 flex items-center gap-2 font-semibold">
            <AlertCircle size={20} aria-hidden="true" />
            Chưa thể bắt đầu làm bài
          </h2>
          <ul className="list-disc space-y-2 pl-5 text-sm">
            {practice.data.reasons.map((reason) => (
              <li key={reason}>{reason}</li>
            ))}
          </ul>
        </section>
      )}
      {practice.needsStartConfirmation && (
        <PracticeStartDialog
          onConfirm={practice.start}
          onCancel={practice.cancelStart}
        />
      )}
      {practice.started && (
        <div className="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_19rem]">
          <aside className="xl:sticky xl:top-24 xl:col-start-2 xl:row-start-1">
            <PracticeQuestionTracker
              {...progress}
              onNavigate={progress.goToQuestion}
            />
          </aside>
          <div className="min-w-0 space-y-5 xl:col-start-1 xl:row-start-1">
            <div className="flex flex-wrap items-center justify-between gap-2 text-sm text-gray-500">
              <p className="flex items-center gap-2">
                <CheckCircle2
                  size={17}
                  className="text-blue-600"
                  aria-hidden="true"
                />
                {progress.complete}/{progress.total} câu hoàn thành
              </p>
              <span>Bạn có thể nộp khi còn câu bỏ trống.</span>
            </div>
            {progress.sections.map((section) => (
              <section
                key={section.type}
                aria-labelledby={`practice-section-${section.order}`}
                className="space-y-4 pt-3"
              >
                <header className="border-b border-blue-100 pb-3">
                  <h2
                    id={`practice-section-${section.order}`}
                    className="text-xl font-semibold text-gray-900"
                  >
                    Phần {section.order}. {section.type}
                  </h2>
                </header>
                {section.questions.map(({ question, order }) => (
                  <div
                    id={practiceQuestionAnchor(question.id)}
                    key={question.id}
                    tabIndex={-1}
                    className="scroll-mt-28 rounded-2xl focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-blue-500"
                  >
                    <PracticeQuestion
                      question={question}
                      order={order}
                      showType={false}
                      response={practice.responses[question.id]}
                      onChange={practice.change}
                      disabled={practice.locked || practice.isSubmitting}
                    />
                  </div>
                ))}
              </section>
            ))}
            <section
              className="space-y-4 rounded-2xl border border-gray-200/80 bg-white p-5 shadow-sm sm:p-6"
              aria-label="Nộp bài kiểm tra"
            >
              {practice.message && (
                <p
                  role="alert"
                  className="rounded-xl border border-red-100 bg-red-50 p-4 text-sm text-red-700"
                >
                  {practice.message}
                </p>
              )}
              {practice.savedAttemptId && !practice.isSubmitting && (
                <Link
                  href={`/exam/attempts/${practice.savedAttemptId}`}
                  className="inline-flex items-center gap-2 text-sm font-medium text-blue-600 underline"
                >
                  Xem bài đã lưu
                  <ArrowRight size={16} aria-hidden="true" />
                </Link>
              )}
              <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
                <div>
                  <h2 className="font-semibold text-gray-900">
                    Nộp bài kiểm tra
                  </h2>
                  <p className="mt-1 text-sm leading-relaxed text-gray-500">
                    {practice.locked
                      ? "Bài đã khóa nội dung để gửi lại an toàn. Nếu cần sửa bài, hãy mở lại đề."
                      : "Kiểm tra câu trả lời và các câu chưa hoàn thành trước khi nộp."}
                  </p>
                </div>
                <button
                  type="button"
                  disabled={practice.isSubmitting}
                  onClick={practice.submit}
                  className="inline-flex shrink-0 items-center justify-center gap-2 rounded-xl bg-blue-600 px-6 py-3 text-sm font-semibold text-white transition hover:bg-blue-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600 disabled:cursor-not-allowed disabled:opacity-50"
                >
                  {practice.isSubmitting ? (
                    <LoaderCircle
                      size={18}
                      className="animate-spin"
                      aria-hidden="true"
                    />
                  ) : (
                    <Send size={18} aria-hidden="true" />
                  )}
                  {practice.isSubmitting
                    ? "Đang chấm bài…"
                    : practice.locked
                      ? "Gửi lại bài nộp"
                      : "Nộp bài"}
                </button>
              </div>
            </section>
          </div>
        </div>
      )}
    </PracticeShell>
  );
}
