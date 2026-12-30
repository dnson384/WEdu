package com.wedu.exam_creation.practice.usecase;

import com.wedu.exam_creation.ai.domain.entity.AiUsageEntity;
import com.wedu.exam_creation.ai.dto.AiAgentAnswerGenerationResultDTO;
import com.wedu.exam_creation.ai.dto.AiAgentAnswerItemDTO;
import com.wedu.exam_creation.ai.dto.AiAgentAnswerMissingDTO;
import com.wedu.exam_creation.ai.dto.AiAgentAnswerRequestDTO;
import com.wedu.exam_creation.ai.dto.AiAgentUsageDTO;
import com.wedu.exam_creation.ai.infrastructure.AIImageService;
import com.wedu.exam_creation.ai.properties.DeepSeekProperties;
import com.wedu.exam_creation.ai.usecase.AiAgentAnswerGenerationAdapter;
import com.wedu.exam_creation.ai.usecase.AiUsageService;
import com.wedu.exam_creation.common.dto.ai.response.AIAnswerResponseDTO;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.exception.AIGenerationException;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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
    private static final long REQUEST_NANOS = TimeUnit.SECONDS.toNanos(340);
    private static final long ANSWER_NANOS = TimeUnit.SECONDS.toNanos(300);
    private static final int MAX_IMAGES_PER_QUESTION = 12;
    private static final int MAX_ENCODED_IMAGE_SIZE = 24 * 1024 * 1024;
    private static final int MAX_LOGGED_MISSING_REASON_LENGTH = 200;
    private static final String INCOMPLETE_MESSAGE =
            "Đã tạo một phần đáp án; bạn có thể chọn thử lại để tạo các câu còn thiếu. Bài đã được lưu.";
    private final IPracticeRepository repo;
    private final AiAgentAnswerGenerationAdapter aiAgent;
    private final AIImageService images;
    private final AiUsageService usage;
    private final DeepSeekProperties modelProperties;
    private final PracticeRules rules;
    private final PracticeGradingService grading;
    private final ExecutorService executor;
    private final Clock clock;
    private final LongSupplier nanoTime;
    private final Runnable pause;

    @Autowired
    public PracticeSubmissionService(
            IPracticeRepository repo,
            AiAgentAnswerGenerationAdapter aiAgent,
            AIImageService images,
            AiUsageService usage,
            DeepSeekProperties modelProperties,
            PracticeRules rules,
            PracticeGradingService grading,
            @Qualifier("aiAnswerExecutor") ExecutorService executor) {
        this(
                repo,
                aiAgent,
                images,
                usage,
                modelProperties,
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
            AiAgentAnswerGenerationAdapter aiAgent,
            AIImageService images,
            AiUsageService usage,
            DeepSeekProperties modelProperties,
            PracticeRules rules,
            PracticeGradingService grading,
            ExecutorService executor,
            Clock clock,
            LongSupplier nanoTime,
            Runnable pause) {
        this.repo = repo;
        this.aiAgent = aiAgent;
        this.images = images;
        this.usage = usage;
        this.modelProperties = modelProperties;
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
            List<QuestionAnswerEntity> answers =
                    resolve(attempt.getQuestions(), attempt.getId(), retryExisting, deadline);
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

    private List<QuestionAnswerEntity> resolve(
            List<Question> questions, String attemptId, boolean retryExisting, long deadline) {
        Map<String, Question> byId = new LinkedHashMap<>();
        for (Question question : questions) {
            byId.putIfAbsent(question.id(), question);
            repo.ensureAnswer(question);
            if (retryExisting) repo.retryAnswer(question.id());
        }
        Map<String, QuestionAnswerEntity> ready = new LinkedHashMap<>();
        Map<String, QuestionAnswerEntity> claimed = new LinkedHashMap<>();
        while (remaining(deadline) > 0) {
            for (String id : byId.keySet()) {
                if (ready.containsKey(id) || claimed.containsKey(id)) continue;
                QuestionAnswerEntity answer = repo.findAnswer(id);
                if (answer == null)
                    throw failure(
                            attemptId,
                            "ANSWER_UNAVAILABLE",
                            "Chưa thể đọc đáp án. Bài đã được lưu.");
                if ("NEEDS_ATTENTION".equals(answer.getStatus()))
                    throw failure(
                            attemptId,
                            "ANSWER_REVIEW_REQUIRED",
                            "Đáp án đang cần moderator xử lý. Bài của bạn đã được lưu.");
                if ("READY".equals(answer.getGenerationStatus()) && answer.getAnswer() != null) {
                    ready.put(id, answer);
                    continue;
                }
                if ("FAILED".equals(answer.getGenerationStatus())
                        || "UNKNOWN".equals(answer.getGenerationStatus()))
                    throw failure(attemptId, "ANSWER_GENERATION_FAILED", answer.getMessage());
                QuestionAnswerEntity taken = repo.claimAnswer(id, clock.instant());
                if (taken != null) claimed.put(id, taken);
            }
            if (ready.size() + claimed.size() == byId.size()) break;
            waitForChange(attemptId);
        }
        if (ready.size() + claimed.size() != byId.size())
            throw failure(
                    attemptId,
                    "PROCESSING_TIMEOUT",
                    "Xử lý vượt thời gian chờ. Bài đã lưu; thử lại sẽ dùng các đáp án đã tạo thành công.");
        if (!claimed.isEmpty()) generateBatch(claimed, byId, ready, attemptId, deadline);
        List<QuestionAnswerEntity> ordered = new ArrayList<>();
        for (Question question : questions) ordered.add(ready.get(question.id()));
        return ordered;
    }

    private void generateBatch(
            Map<String, QuestionAnswerEntity> claimed,
            Map<String, Question> byId,
            Map<String, QuestionAnswerEntity> ready,
            String attemptId,
            long deadline) {
        List<AiAgentAnswerRequestDTO> requests;
        try {
            requests = buildRequests(claimed, byId);
        } catch (BadRequestException invalid) {
            throw failAll(claimed, attemptId, "FAILED", "ANSWER_INVALID", invalid.getMessage());
        }
        AiUsageEntity started;
        try {
            started = usage.begin(modelProperties.getModel());
        } catch (AiAccessException denied) {
            throw failAll(claimed, attemptId, "FAILED", denied.getCode(), denied.getMessage());
        }
        Future<AiAgentAnswerGenerationResultDTO> future;
        try {
            future = executor.submit(() -> aiAgent.generateAnswers(requests));
        } catch (RejectedExecutionException busy) {
            usage.complete(started, null, null, null, null);
            throw failAll(
                    claimed,
                    attemptId,
                    "FAILED",
                    "AI_BUSY",
                    "Dịch vụ tạo đáp án đang bận. Bài đã lưu; vui lòng thử lại sau.");
        }
        AiAgentAnswerGenerationResultDTO response;
        try {
            response =
                    future.get(
                            Math.min(ANSWER_NANOS, Math.max(1, remaining(deadline))),
                            TimeUnit.NANOSECONDS);
        } catch (TimeoutException timeout) {
            future.cancel(true);
            usage.complete(started, null, null, null, null);
            throw failAll(
                    claimed,
                    attemptId,
                    "UNKNOWN",
                    "AI_TIMEOUT",
                    "Chưa nhận được đáp án trong thời gian chờ. Bài đã lưu; bạn có thể yêu cầu thử lại.");
        } catch (InterruptedException interrupted) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            usage.complete(started, null, null, null, null);
            throw failAll(
                    claimed,
                    attemptId,
                    "UNKNOWN",
                    "PROCESSING_INTERRUPTED",
                    "Xử lý bị gián đoạn. Bài đã được lưu.");
        } catch (ExecutionException failed) {
            usage.complete(started, null, null, null, null);
            Throwable cause = failed.getCause();
            if (cause instanceof AiAccessException denied)
                throw failAll(claimed, attemptId, "FAILED", denied.getCode(), denied.getMessage());
            if (cause instanceof BadRequestException invalid)
                throw failAll(claimed, attemptId, "FAILED", "ANSWER_INVALID", invalid.getMessage());
            if (cause instanceof RestClientResponseException
                    || cause instanceof AIGenerationException)
                throw failAll(
                        claimed,
                        attemptId,
                        "FAILED",
                        "AI_REJECTED",
                        "Dịch vụ AI chưa thể tạo đáp án. Bài đã lưu; vui lòng thử lại.");
            throw failAll(
                    claimed,
                    attemptId,
                    "UNKNOWN",
                    "AI_UNAVAILABLE",
                    "Kết nối tạo đáp án bị gián đoạn. Bài đã lưu; bạn có thể yêu cầu thử lại.");
        }

        AiAgentUsageDTO usageDTO = response == null ? null : response.usage();
        usage.complete(
                started,
                usageDTO == null ? null : usageDTO.getPromptTokens(),
                usageDTO == null ? null : usageDTO.getCompletionTokens(),
                usageDTO == null ? null : usageDTO.getTotalTokens(),
                usageDTO == null ? null : usageDTO.getCacheHitTokens());
        Map<String, Answer> validated = new LinkedHashMap<>();
        Map<String, String> missingReasons = new LinkedHashMap<>();
        if (response != null) {
            if (response.answers() != null) {
                Set<String> seen = new HashSet<>();
                for (AiAgentAnswerItemDTO item : response.answers()) {
                    if (item == null
                            || item.id() == null
                            || !claimed.containsKey(item.id())
                            || !seen.add(item.id())
                            || item.answer() == null) continue;
                    try {
                        AIAnswerResponseDTO dto = item.answer();
                        Answer value =
                                new Answer(
                                        dto.choice(),
                                        dto.statements(),
                                        dto.accepted(),
                                        dto.numericValue(),
                                        dto.tolerance(),
                                        dto.unit(),
                                        dto.explanation(),
                                        dto.content());
                        rules.validateGeneratedAnswer(byId.get(item.id()), value);
                        validated.put(item.id(), value);
                    } catch (RuntimeException invalid) {
                        missingReasons.put(item.id(), "Đáp án AI không đúng cấu trúc");
                    }
                }
            }
            if (response.missing() != null) {
                for (AiAgentAnswerMissingDTO item : response.missing()) {
                    if (item == null
                            || item.id() == null
                            || !claimed.containsKey(item.id())
                            || validated.containsKey(item.id())) continue;
                    missingReasons.putIfAbsent(item.id(), item.reason());
                }
            }
        }
        for (Map.Entry<String, Answer> entry : validated.entrySet()) {
            QuestionAnswerEntity answer = claimed.get(entry.getKey());
            repo.finishAnswer(
                    answer.getId(), answer.getClaimToken(), entry.getValue(), "READY", null);
        }
        for (String id : validated.keySet()) {
            QuestionAnswerEntity persisted = repo.findAnswer(id);
            if (persisted == null
                    || persisted.getAnswer() == null
                    || !"READY".equals(persisted.getGenerationStatus())
                    || persisted.getUpdatedAt() == null) {
                throw failure(
                        attemptId, "ANSWER_UNAVAILABLE", "Chưa thể đọc đáp án. Bài đã được lưu.");
            }
            ready.put(id, persisted);
        }
        List<String> missingIds = new ArrayList<>();
        for (String id : claimed.keySet()) {
            if (validated.containsKey(id)) continue;
            missingIds.add(id);
            String reason = missingReasons.get(id);
            String state = uncertainReason(reason) ? "UNKNOWN" : "FAILED";
            QuestionAnswerEntity answer = claimed.get(id);
            repo.finishAnswer(
                    answer.getId(), answer.getClaimToken(), null, state, INCOMPLETE_MESSAGE);
            LOG.warn(
                    "Không tạo được đáp án cho câu {}; trạng thái {}, lý do: {}",
                    id,
                    state,
                    truncateReason(reason));
        }
        if (!missingIds.isEmpty()) {
            throw failure(attemptId, "ANSWER_GENERATION_INCOMPLETE", INCOMPLETE_MESSAGE);
        }
    }

    private static boolean uncertainReason(String reason) {
        if (reason == null) return false;
        String lower = reason.toLowerCase(Locale.ROOT);
        return lower.contains("timeout")
                || lower.contains("wall-clock")
                || lower.contains("kết nối")
                || lower.contains("gián đoạn");
    }

    private static String truncateReason(String reason) {
        if (reason == null || reason.isBlank()) return "không rõ";
        String clean = reason.replaceAll("\\s+", " ").trim();
        return clean.length() <= MAX_LOGGED_MISSING_REASON_LENGTH
                ? clean
                : clean.substring(0, MAX_LOGGED_MISSING_REASON_LENGTH) + "...";
    }

    private List<AiAgentAnswerRequestDTO> buildRequests(
            Map<String, QuestionAnswerEntity> claimed, Map<String, Question> byId) {
        List<AiAgentAnswerRequestDTO> requests = new ArrayList<>();
        for (String id : claimed.keySet()) {
            Question question = byId.get(id);
            List<ContentDTO> contents = new ArrayList<>();
            contents.add(question.question());
            contents.addAll(question.options());
            Map<String, String> imageDataUrls = new TreeMap<>();
            int encodedSize = 0;
            for (ContentDTO content : contents) {
                if (content == null
                        || content.getVariables() == null
                        || content.getVariables().getImage() == null) continue;
                for (String key : new TreeSet<>(content.getVariables().getImage().values())) {
                    if (imageDataUrls.containsKey(key)) continue;
                    if (imageDataUrls.size() >= MAX_IMAGES_PER_QUESTION)
                        throw new BadRequestException(
                                "Câu có quá nhiều ảnh; cần moderator nhập đáp án");
                    String data = images.dataUrl(key);
                    encodedSize += data.length();
                    if (encodedSize > MAX_ENCODED_IMAGE_SIZE)
                        throw new BadRequestException(
                                "Tổng dữ liệu ảnh vượt giới hạn; cần moderator nhập đáp án");
                    imageDataUrls.put(key, data);
                }
            }
            requests.add(
                    new AiAgentAnswerRequestDTO(
                            id,
                            question.type(),
                            question.version(),
                            question.question(),
                            question.options(),
                            imageDataUrls));
        }
        return requests;
    }

    private PracticeProcessingException failAll(
            Map<String, QuestionAnswerEntity> claimed,
            String attemptId,
            String state,
            String code,
            String message) {
        for (QuestionAnswerEntity answer : claimed.values())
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
