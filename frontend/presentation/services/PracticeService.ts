import axios from "axios";
import {
  AnswerDetail,
  AttemptDetail,
  AttemptSummary,
  PracticePage,
  PracticeSubmission,
  PreparedPractice,
} from "@/domain/entities/practice.entity";

const base = "/api/practice";
export class PracticeService {
  async prepare(id: string) {
    return (
      await axios.get<PreparedPractice>(
        `${base}/exam/${encodeURIComponent(id)}/practice`,
      )
    ).data;
  }
  async submit(id: string, body: PracticeSubmission) {
    return (
      await axios.post<AttemptDetail>(
        `${base}/exam/${encodeURIComponent(id)}/attempts`,
        body,
        { timeout: 360000 },
      )
    ).data;
  }
  async history(page: number, examId?: string) {
    return (
      await axios.get<PracticePage<AttemptSummary>>(`${base}/exam-attempts`, {
        params: { page, examId },
      })
    ).data;
  }
  async detail(id: string) {
    return (
      await axios.get<AttemptDetail>(
        `${base}/exam-attempts/${encodeURIComponent(id)}`,
      )
    ).data;
  }
  async retry(id: string) {
    return (
      await axios.post<AttemptDetail>(
        `${base}/exam-attempts/${encodeURIComponent(id)}/retry-answers`,
        {},
        { timeout: 360000 },
      )
    ).data;
  }
  async answers(page: number) {
    return (
      await axios.get<PracticePage<AnswerDetail>>(
        `${base}/moderator/question-answers`,
        { params: { page } },
      )
    ).data;
  }
  async edit(id: string, answer: FormData) {
    await axios.patch(
      `${base}/moderator/question-answers/${encodeURIComponent(id)}`,
      answer,
    );
  }
  async review(
    id: string,
    updatedAt: string,
    action: "approve" | "needs-attention",
  ) {
    await axios.post(
      `${base}/moderator/question-answers/${encodeURIComponent(id)}/${action}`,
      { updatedAt },
    );
  }
}
export const practiceService = new PracticeService();
