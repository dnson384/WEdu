package com.wedu.exam_creation.practice.usecase;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.wedu.exam_creation.common.exception.BadRequestException;
import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Response;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.PracticeModels.Score;
import com.wedu.exam_creation.practice.domain.PracticeModels.ShortAnswerEvaluation;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class PracticeRules {
    private final ObjectMapper mapper;

    public PracticeRules(ObjectMapper mapper) {
        this.mapper = mapper.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    public String fingerprint(Object value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            mapper.writeValueAsString(value)
                                                    .getBytes(StandardCharsets.UTF_8)));
        } catch (JsonProcessingException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Không thể xác định phiên bản bài", failure);
        }
    }

    public void validateResponses(List<Question> questions, List<Response> responses) {
        if (responses == null || responses.size() > questions.size())
            throw new BadRequestException("Danh sách câu trả lời không hợp lệ");
        Set<String> seen = new HashSet<>();
        for (Response response : responses) {
            if (response == null || !seen.add(response.questionId()))
                throw new BadRequestException("Câu trả lời bị trùng hoặc trống");
            Question q =
                    questions.stream()
                            .filter(item -> item.id().equals(response.questionId()))
                            .findFirst()
                            .orElseThrow(
                                    () -> new BadRequestException("Câu trả lời không thuộc đề"));
            if (response.text() != null && response.text().length() > 1000)
                throw new BadRequestException("Trả lời ngắn tối đa 1000 ký tự");
            boolean invalid =
                    switch (q.type()) {
                        case "Nhiều lựa chọn" ->
                                response.statements() != null
                                        || response.text() != null
                                        || (response.choice() != null
                                                && (response.choice() < 0
                                                        || response.choice()
                                                                >= q.options().size()));
                        case "Đúng sai" ->
                                response.choice() != null
                                        || response.text() != null
                                        || (response.statements() != null
                                                && response.statements().size()
                                                        != q.options().size());
                        case "Trả lời ngắn" ->
                                response.choice() != null || response.statements() != null;
                        default -> true;
                    };
            if (invalid) throw new BadRequestException("Câu trả lời không đúng loại câu hỏi");
        }
    }

    public void validateAnswer(Question q, Answer a) {
        if (a == null) throw new BadRequestException("Thiếu đáp án");
        if (a.content() != null) AnswerContentService.validate(a.content());
        else if (a.explanation() == null
                || a.explanation().isBlank()
                || a.explanation().length() > 20000)
            throw new BadRequestException("Cần đáp án và lời giải hợp lệ");
        boolean invalid =
                switch (q.type()) {
                    case "Nhiều lựa chọn" ->
                            a.choice() == null
                                    || a.choice() < 0
                                    || a.choice() >= q.options().size()
                                    || a.statements() != null
                                    || a.numericValue() != null;
                    case "Đúng sai" ->
                            a.statements() == null
                                    || a.statements().size() != q.options().size()
                                    || a.statements().stream().anyMatch(Objects::isNull)
                                    || a.choice() != null
                                    || a.numericValue() != null;
                    case "Trả lời ngắn" ->
                            a.choice() != null
                                    || a.statements() != null
                                    || (a.numericValue() == null
                                            && (a.accepted() == null
                                                    || a.accepted().isEmpty()
                                                    || a.accepted().stream()
                                                            .anyMatch(
                                                                    s -> s == null || s.isBlank())))
                                    || (a.numericValue() != null
                                            && (a.tolerance() == null
                                                    || a.tolerance().signum() < 0));
                    default -> true;
                };
        if (invalid) throw new BadRequestException("Đáp án không phù hợp với loại câu hỏi");
    }

    public void validateGeneratedAnswer(Question question, Answer answer) {
        if (answer == null || answer.content() == null)
            throw new BadRequestException("AI chưa trả nội dung đáp án theo template/variables");
        validateAnswer(question, answer);
        Set<String> allowedImages =
                new HashSet<>(AnswerContentService.images(question.question()).values());
        question.options()
                .forEach(
                        content ->
                                allowedImages.addAll(
                                        AnswerContentService.images(content).values()));
        if (!allowedImages.containsAll(AnswerContentService.images(answer.content()).values()))
            throw new BadRequestException("AI tham chiếu ảnh ngoài câu hỏi");
    }

    public String shortAnswerFingerprint(
            Question question, Response response, QuestionAnswerEntity answer) {
        return fingerprint(
                List.of(
                        question,
                        response,
                        answer.getId(),
                        answer.getRevision(),
                        "APPROVED".equals(answer.getStatus()),
                        answer.getAnswer()));
    }

    public Result grade(
            ExamAttemptEntity attempt, List<QuestionAnswerEntity> answers, Instant now) {
        List<Score> scores = new ArrayList<>();
        boolean official = true;
        for (Question q : attempt.getQuestions()) {
            QuestionAnswerEntity entity =
                    answers.stream()
                            .filter(a -> a != null && a.getId().equals(q.id() + ":" + q.version()))
                            .findFirst()
                            .orElse(null);
            if (entity == null
                    || entity.getAnswer() == null
                    || !"READY".equals(entity.getGenerationStatus())
                    || "NEEDS_ATTENTION".equals(entity.getStatus())) return null;
            Answer a = entity.getAnswer();
            validateAnswer(q, a);
            boolean approved = "APPROVED".equals(entity.getStatus());
            official &= approved;
            long count =
                    attempt.getQuestions().stream()
                            .filter(item -> item.type().equals(q.type()))
                            .count();
            BigDecimal maximum =
                    BigDecimal.valueOf("Đúng sai".equals(q.type()) ? 4 : 3)
                            .divide(BigDecimal.valueOf(count), 16, RoundingMode.HALF_UP);
            Response response =
                    attempt.getResponses().stream()
                            .filter(item -> item.questionId().equals(q.id()))
                            .findFirst()
                            .orElse(null);
            BigDecimal earned = BigDecimal.ZERO;
            if (response != null) {
                if ("Nhiều lựa chọn".equals(q.type())
                        && Objects.equals(a.choice(), response.choice())) earned = maximum;
                if ("Trả lời ngắn".equals(q.type())
                        && response.text() != null
                        && !response.text().isBlank()) {
                    String key = shortAnswerFingerprint(q, response, entity);
                    ShortAnswerEvaluation evaluation =
                            attempt.getShortAnswerEvaluations() == null
                                    ? null
                                    : attempt.getShortAnswerEvaluations().stream()
                                            .filter(
                                                    value ->
                                                            q.id().equals(value.questionId())
                                                                    && key.equals(
                                                                            value.fingerprint()))
                                            .findFirst()
                                            .orElse(null);
                    if (evaluation == null) return null;
                    if (evaluation.accepted()) earned = maximum;
                }
                if ("Đúng sai".equals(q.type()) && response.statements() != null) {
                    int correct = 0;
                    for (int i = 0; i < a.statements().size(); i++)
                        if (Objects.equals(a.statements().get(i), response.statements().get(i)))
                            correct++;
                    earned =
                            maximum.multiply(BigDecimal.valueOf(correct))
                                    .divide(
                                            BigDecimal.valueOf(a.statements().size()),
                                            16,
                                            RoundingMode.HALF_UP);
                }
            }
            scores.add(
                    new Score(
                            q.id(),
                            earned,
                            maximum,
                            entity.getId(),
                            entity.getRevision(),
                            approved,
                            a));
        }
        BigDecimal total =
                scores.stream()
                        .map(Score::earned)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .setScale(2, RoundingMode.HALF_UP);
        return new Result(
                official ? "OFFICIAL" : "PROVISIONAL", total, scores, now, fingerprint(scores));
    }
}
