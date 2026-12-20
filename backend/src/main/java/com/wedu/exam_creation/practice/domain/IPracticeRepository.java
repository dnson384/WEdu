package com.wedu.exam_creation.practice.domain;

import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.PracticeModels.ShortAnswerEvaluation;
import java.time.Instant;
import java.util.List;

public interface IPracticeRepository {
    ExamAttemptEntity findAttempt(String userId, String id);

    ExamAttemptEntity findSubmission(String userId, String key);

    ExamAttemptEntity insertAttempt(ExamAttemptEntity attempt);

    List<ExamAttemptEntity> listAttempts(String userId, String examId, int page);

    long countAttempts(String userId, String examId);

    QuestionAnswerEntity findAnswer(String id);

    void ensureAnswer(Question question);

    List<QuestionAnswerEntity> listAnswers(int page);

    long countAnswers();

    boolean reviseAnswer(
            String id,
            Instant updatedAt,
            Answer answer,
            String status,
            String reviewer,
            Instant now);

    boolean scheduleRegrade();

    void retryAnswer(String id);

    QuestionAnswerEntity claimAnswer(String id, Instant now);

    void finishAnswer(String id, String token, Answer answer, String status, String message);

    void expireAnswerClaims(Instant now);

    ExamAttemptEntity claimAttempt(Instant now);

    ExamAttemptEntity claimSubmission(String userId, String id, Instant now);

    void expireAttemptClaims(Instant now);

    boolean saveShortAnswerEvaluations(
            String id, String token, List<ShortAnswerEvaluation> evaluations, Instant now);

    ExamAttemptEntity finishAttempt(
            String id, String token, Result result, String message, Instant now);
}
