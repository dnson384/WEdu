import { Content } from "./exam.entity";

export interface PracticeQuestion {
  id: string;
  type: string;
  version: string;
  question: Content;
  options: Content[];
}
export interface PreparedPractice {
  examId: string;
  name: string;
  version: string;
  questions: PracticeQuestion[];
  reasons: string[];
}
export interface PracticeResponse {
  questionId: string;
  choice: number | null;
  statements: (boolean | null)[] | null;
  text: string | null;
}
export interface PracticeSubmission {
  version: string;
  idempotencyKey: string;
  responses: PracticeResponse[];
}
export interface QuestionAnswer {
  choice: number | null;
  statements: boolean[] | null;
  accepted: string[] | null;
  numericValue: number | null;
  tolerance: number | null;
  unit: string | null;
  explanation?: string | null;
  content?: Content | null;
}
export interface PracticeScore {
  questionId: string;
  earned: number;
  maximum: number;
  answerId: string;
  answerRevision: number;
  official: boolean;
  answer: QuestionAnswer;
}
export interface PracticeResult {
  status: string;
  total: number;
  scores: PracticeScore[];
  gradedAt: string;
  signature: string;
}
export interface AttemptSummary {
  id: string;
  examId: string;
  examName: string;
  submittedAt: string;
  status: string;
  total: number | null;
}
export interface AttemptDetail extends Omit<AttemptSummary, "total"> {
  questions: PracticeQuestion[];
  responses: PracticeResponse[];
  result: PracticeResult | null;
  history: PracticeResult[];
  message: string | null;
}
export interface AnswerDetail {
  id: string;
  question: PracticeQuestion;
  answer: QuestionAnswer | null;
  status: string;
  generationStatus: string;
  revision: number;
  reviewedBy: string | null;
  reviewedAt: string | null;
  message: string | null;
}
export interface PracticePage<T> {
  items: T[];
  total: number;
  page: number;
  pageSize: number;
}

export const practiceStatus = (status: string) =>
  ({
    OFFICIAL: "Điểm chính thức",
    PROVISIONAL: "Điểm dự kiến",
    WAITING_ANSWERS: "Chờ đáp án",
    PROCESSING: "Đang lấy đáp án và chấm điểm",
    PENDING_REVIEW: "Chờ duyệt",
    APPROVED: "Đã duyệt",
    NEEDS_ATTENTION: "Cần xử lý",
    QUEUED: "Đang xếp hàng",
    RUNNING: "AI đang tạo",
    READY: "Đã có đáp án",
    FAILED: "Tạo đáp án thất bại",
    UNKNOWN: "Cần kiểm tra kết quả AI",
  })[status] || status;
