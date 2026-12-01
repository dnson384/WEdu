package com.wedu.exam_creation.practice.usecase;

import com.wedu.exam_creation.ai.usecase.AIAnswerGenerationService;
import com.wedu.exam_creation.common.dto.ai.request.GenerateAnswerRequestDTO;
import com.wedu.exam_creation.common.dto.ai.response.AIAnswerResponseDTO;
import com.wedu.exam_creation.common.exception.AiAccessException;
import com.wedu.exam_creation.common.exception.BadRequestException;
import com.wedu.exam_creation.common.exception.NotFoundException;
import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.IPracticeRepository;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.PracticeProcessingException;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientResponseException;

@Service
public class PracticeSubmissionService {
    private static final Logger LOG = LoggerFactory.getLogger(PracticeSubmissionService.class);
    private static final long REQUEST_NANOS = TimeUnit.MINUTES.toNanos(5);
    private static final long ANSWER_NANOS = TimeUnit.SECONDS.toNanos(45);
    private final IPracticeRepository repo;
    private final AIAnswerGenerationService ai;
    private final PracticeRules rules;
    private final PracticeGradingService grading;
    private final ExecutorService executor;
    private final Clock clock;
    private final LongSupplier nanoTime;
    private final Runnable pause;

    @Autowired
    public PracticeSubmissionService(
            IPracticeRepository repo,
            AIAnswerGenerationService ai,
            PracticeRules rules,
            PracticeGradingService grading,
            @Qualifier("aiAnswerExecutor") ExecutorService executor) {
        this(
                repo,
                ai,
                rules,
                grading,
                executor,
                Clock.systemUTC(),
                System::nanoTime,
                () -> {
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });
    }

    PracticeSubmissionService(
            IPracticeRepository repo,
            AIAnswerGenerationService ai,
            PracticeRules rules,
            PracticeGradingService grading,
            ExecutorService executor,
            Clock clock,
            LongSupplier nanoTime,
            Runnable pause) {
        this.repo = repo;
        this.ai = ai;
        this.rules = rules;
        this.grading = grading;
        this.executor = executor;
        this.clock = clock;
        this.nanoTime = nanoTime;
        this.pause = pause;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ExamAttemptEntity complete(ExamAttemptEntity original, boolean retryExisting) {
        repo.expireAnswerClaims(clock.instant());
        repo.expireAttemptClaims(clock.instant());
        long deadline = nanoTime.getAsLong() + REQUEST_NANOS;
        boolean waitedForSubmission = false;
        while (remaining(deadline) > 0) {
            ExamAttemptEntity current = repo.findAttempt(original.getUserId(), original.getId());
            if (current == null) throw new NotFoundException("Không tìm thấy bài đã nộp");
            if (current.getResult() != null) return current;
            if (waitedForSubmission && "WAITING_ANSWERS".equals(current.getStatus()))
                throw failure(current.getId(), "ANSWER_PROCESSING_FAILED", current.getMessage());
            ExamAttemptEntity claimed =
                    repo.claimSubmission(original.getUserId(), original.getId(), clock.instant());
            if (claimed != null) return process(claimed, retryExisting, deadline);
            waitedForSubmission |= "PROCESSING".equals(current.getStatus());
            waitForChange(original.getId());
        }
        throw failure(
                original.getId(),
                "SUBMISSION_BUSY",
                "Bài đã lưu và vẫn đang xử lý. Vui lòng thử lại sau.");
    }

    private ExamAttemptEntity process(
            ExamAttemptEntity attempt, boolean retryExisting, long deadline) {
        try {
            List<QuestionAnswerEntity> answers = new ArrayList<>();
            for (Question question : attempt.getQuestions())
                answers.add(resolve(question, attempt.getId(), retryExisting, deadline));
            Result result = grading.grade(attempt, answers, clock.instant(), remaining(deadline));
            if (result == null)
                throw failure(
                        attempt.getId(),
                        "ANSWER_REVIEW_REQUIRED",
                        "Đáp án đang cần moderator xử lý. Bài của bạn đã được lưu.");
            ExamAttemptEntity saved =
                    repo.finishAttempt(
                            attempt.getId(),
                            attempt.getClaimToken(),
                            result,
                            null,
                            clock.instant());
            if (saved == null)
                throw failure(
                        attempt.getId(),
                        "SUBMISSION_BUSY",
                        "Bài đã lưu nhưng quyền xử lý đã thay đổi. Vui lòng tải lại kết quả.");
            return saved;
        } catch (PracticeProcessingException known) {
            release(attempt, known.getMessage());
            throw known;
        } catch (RuntimeException unavailable) {
            String message = "Bài đã lưu nhưng chưa thể hoàn tất chấm điểm. Vui lòng thử lại.";
            release(attempt, message);
            throw failure(attempt.getId(), "PROCESSING_UNAVAILABLE", message);
        }
    }

    private QuestionAnswerEntity resolve(
            Question question, String attemptId, boolean retryExisting, long deadline) {
        String id = question.id() + ":" + question.version();
        repo.ensureAnswer(question);
        if (retryExisting) repo.retryAnswer(id);
        while (remaining(deadline) > 0) {
            QuestionAnswerEntity answer = repo.findAnswer(id);
            if (answer == null)
                throw failure(
                        attemptId, "ANSWER_UNAVAILABLE", "Chưa thể đọc đáp án. Bài đã được lưu.");
            if ("NEEDS_ATTENTION".equals(answer.getStatus()))
                throw failure(
                        attemptId,
                        "ANSWER_REVIEW_REQUIRED",
                        "Đáp án đang cần moderator xử lý. Bài của bạn đã được lưu.");
            if ("READY".equals(answer.getGenerationStatus()) && answer.getAnswer() != null)
                return answer;
            if ("FAILED".equals(answer.getGenerationStatus())
                    || "UNKNOWN".equals(answer.getGenerationStatus()))
                throw failure(attemptId, "ANSWER_GENERATION_FAILED", answer.getMessage());
            QuestionAnswerEntity claimed = repo.claimAnswer(id, clock.instant());
            if (claimed != null) generate(claimed, attemptId, deadline);
            else waitForChange(attemptId);
        }
        throw failure(
                attemptId,
                "PROCESSING_TIMEOUT",
                "Xử lý vượt thời gian chờ. Bài đã lưu; thử lại sẽ dùng các đáp án đã tạo thành công.");
    }

    private void generate(QuestionAnswerEntity answer, String attemptId, long deadline) {
        Future<AIAnswerResponseDTO> future;
        try {
            Question question = answer.getQuestion();
            GenerateAnswerRequestDTO request =
                    new GenerateAnswerRequestDTO(
                            question.id(),
                            question.type(),
                            question.version(),
                            question.question(),
                            question.options());
            future = executor.submit(() -> ai.generate(request));
        } catch (RejectedExecutionException busy) {
            throw failAnswer(
                    answer,
                    attemptId,
                    "FAILED",
                    "AI_BUSY",
                    "Dịch vụ tạo đáp án đang bận. Bài đã lưu; vui lòng thử lại sau.");
        }
        try {
            AIAnswerResponseDTO response =
                    future.get(
                            Math.min(ANSWER_NANOS, Math.max(1, remaining(deadline))),
                            TimeUnit.NANOSECONDS);
            Answer value =
                    response == null
                            ? null
                            : new Answer(
                                    response.choice(),
                                    response.statements(),
                                    response.accepted(),
                                    response.numericValue(),
                                    response.tolerance(),
                                    response.unit(),
                                    response.explanation(),
                                    response.content());
            rules.validateGeneratedAnswer(answer.getQuestion(), value);
            repo.finishAnswer(answer.getId(), answer.getClaimToken(), value, "READY", null);
        } catch (TimeoutException timeout) {
            future.cancel(true);
            throw failAnswer(
                    answer,
                    attemptId,
                    "UNKNOWN",
                    "AI_TIMEOUT",
                    "Chưa nhận được đáp án trong thời gian chờ. Bài đã lưu; bạn có thể yêu cầu thử lại.");
        } catch (InterruptedException interrupted) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw failAnswer(
                    answer,
                    attemptId,
                    "UNKNOWN",
                    "PROCESSING_INTERRUPTED",
                    "Xử lý bị gián đoạn. Bài đã được lưu.");
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof AiAccessException denied)
                throw failAnswer(
                        answer, attemptId, "FAILED", denied.getCode(), denied.getMessage());
            if (cause instanceof BadRequestException invalid)
                throw failAnswer(
                        answer, attemptId, "FAILED", "ANSWER_INVALID", invalid.getMessage());
            if (cause instanceof RestClientResponseException)
                throw failAnswer(
                        answer,
                        attemptId,
                        "FAILED",
                        "AI_REJECTED",
                        "Dịch vụ AI chưa thể tạo đáp án. Bài đã lưu; vui lòng thử lại.");
            throw failAnswer(
                    answer,
                    attemptId,
                    "UNKNOWN",
                    "AI_UNAVAILABLE",
                    "Kết nối tạo đáp án bị gián đoạn. Bài đã lưu; bạn có thể yêu cầu thử lại.");
        } catch (BadRequestException invalid) {
            throw failAnswer(answer, attemptId, "FAILED", "ANSWER_INVALID", invalid.getMessage());
        }
    }

    private PracticeProcessingException failAnswer(
            QuestionAnswerEntity answer,
            String attemptId,
            String state,
            String code,
            String message) {
        repo.finishAnswer(answer.getId(), answer.getClaimToken(), null, state, message);
        return failure(attemptId, code, message);
    }

    private PracticeProcessingException failure(String attemptId, String code, String message) {
        return new PracticeProcessingException(
                attemptId,
                code,
                message == null
                        ? "Bài đã lưu; chưa thể hoàn tất đáp án. Vui lòng thử lại."
                        : message);
    }

    private long remaining(long deadline) {
        return deadline - nanoTime.getAsLong();
    }

    private void waitForChange(String attemptId) {
        if (Thread.currentThread().isInterrupted())
            throw failure(
                    attemptId, "PROCESSING_INTERRUPTED", "Xử lý bị gián đoạn. Bài đã được lưu.");
        pause.run();
    }

    private void release(ExamAttemptEntity attempt, String message) {
        try {
            repo.finishAttempt(
                    attempt.getId(), attempt.getClaimToken(), null, message, clock.instant());
        } catch (RuntimeException unavailable) {
            LOG.warn(
                    "Cannot update saved practice attempt: {}",
                    unavailable.getClass().getSimpleName());
        }
    }
}
