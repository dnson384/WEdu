package com.wedu.exam_creation.practice.usecase;

import com.wedu.exam_creation.ai.usecase.AIShortAnswerGradingService;
import com.wedu.exam_creation.common.dto.ai.request.GenerateAnswerRequestDTO;
import com.wedu.exam_creation.common.dto.ai.request.GradeShortAnswerRequestDTO;
import com.wedu.exam_creation.common.dto.ai.response.AIAnswerResponseDTO;
import com.wedu.exam_creation.common.dto.ai.response.AIShortAnswerGradeDTO;
import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.IPracticeRepository;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Response;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.PracticeModels.ShortAnswerEvaluation;
import com.wedu.exam_creation.practice.domain.PracticeProcessingException;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PracticeGradingService {
    private final IPracticeRepository repo;
    private final PracticeRules rules;
    private final AIShortAnswerGradingService ai;
    private final ExecutorService executor;

    public PracticeGradingService(
            IPracticeRepository repo,
            PracticeRules rules,
            AIShortAnswerGradingService ai,
            @Qualifier("aiAnswerExecutor") ExecutorService executor) {
        this.repo = repo;
        this.rules = rules;
        this.ai = ai;
        this.executor = executor;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Result grade(
            ExamAttemptEntity attempt,
            List<QuestionAnswerEntity> answers,
            Instant now,
            long budgetNanos) {
        for (Question question : attempt.getQuestions()) {
            QuestionAnswerEntity answer = findAnswer(question, answers);
            if (answer == null
                    || answer.getAnswer() == null
                    || !"READY".equals(answer.getGenerationStatus())
                    || "NEEDS_ATTENTION".equals(answer.getStatus())) return null;
            rules.validateAnswer(question, answer.getAnswer());
        }
        long startedNanos = System.nanoTime();
        long deadline = startedNanos + Math.min(budgetNanos, TimeUnit.MINUTES.toNanos(5));
        List<ShortAnswerEvaluation> evaluations =
                attempt.getShortAnswerEvaluations() == null
                        ? new ArrayList<>()
                        : new ArrayList<>(attempt.getShortAnswerEvaluations());
        for (Question question : attempt.getQuestions()) {
            if (!"Trả lời ngắn".equals(question.type())) continue;
            Response response =
                    attempt.getResponses().stream()
                            .filter(value -> question.id().equals(value.questionId()))
                            .findFirst()
                            .orElse(null);
            if (response == null || response.text() == null || response.text().isBlank()) continue;
            QuestionAnswerEntity reference = findAnswer(question, answers);
            String fingerprint = rules.shortAnswerFingerprint(question, response, reference);
            if (evaluations.stream()
                    .anyMatch(
                            value ->
                                    fingerprint.equals(value.fingerprint())
                                            && ai.version().equals(value.graderVersion())))
                continue;
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw unavailable(attempt);
            Answer answer = reference.getAnswer();
            GradeShortAnswerRequestDTO request =
                    new GradeShortAnswerRequestDTO(
                            new GenerateAnswerRequestDTO(
                                    question.id(),
                                    question.type(),
                                    question.version(),
                                    question.question(),
                                    question.options()),
                            new AIAnswerResponseDTO(
                                    answer.choice(),
                                    answer.statements(),
                                    answer.accepted(),
                                    answer.numericValue(),
                                    answer.tolerance(),
                                    answer.unit(),
                                    answer.explanation(),
                                    answer.content()),
                            "APPROVED".equals(reference.getStatus()),
                            response.text());
            AIShortAnswerGradeDTO grade = evaluate(attempt, request, remaining);
            if (grade == null
                    || grade.reason() == null
                    || grade.reason().isBlank()
                    || grade.reason().length() > 2000
                    || grade.model() == null) throw unavailable(attempt);
            evaluations.removeIf(value -> question.id().equals(value.questionId()));
            evaluations.add(
                    new ShortAnswerEvaluation(
                            question.id(),
                            fingerprint,
                            ai.version(),
                            grade.accepted(),
                            grade.reason(),
                            grade.model(),
                            now));
            if (!repo.saveShortAnswerEvaluations(
                    attempt.getId(),
                    attempt.getClaimToken(),
                    evaluations,
                    now.plusNanos(System.nanoTime() - startedNanos))) throw unavailable(attempt);
            attempt.setShortAnswerEvaluations(new ArrayList<>(evaluations));
        }
        return rules.grade(attempt, answers, now);
    }

    private QuestionAnswerEntity findAnswer(Question question, List<QuestionAnswerEntity> answers) {
        return answers.stream()
                .filter(
                        value ->
                                value != null
                                        && (question.id() + ":" + question.version())
                                                .equals(value.getId()))
                .findFirst()
                .orElse(null);
    }

    private AIShortAnswerGradeDTO evaluate(
            ExamAttemptEntity attempt, GradeShortAnswerRequestDTO request, long remaining) {
        Future<AIShortAnswerGradeDTO> future;
        try {
            future = executor.submit(() -> ai.grade(request));
        } catch (RuntimeException busy) {
            throw unavailable(attempt);
        }
        try {
            return future.get(
                    Math.min(remaining, TimeUnit.SECONDS.toNanos(45)), TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw unavailable(attempt);
        } catch (TimeoutException timeout) {
            future.cancel(true);
            throw unavailable(attempt);
        } catch (ExecutionException failure) {
            throw unavailable(attempt);
        }
    }

    private PracticeProcessingException unavailable(ExamAttemptEntity attempt) {
        return new PracticeProcessingException(
                attempt.getId(),
                "SHORT_ANSWER_GRADING_UNAVAILABLE",
                "Bài đã lưu; chưa thể hoàn tất chấm trả lời ngắn bằng AI. Vui lòng thử lại sau.");
    }
}
