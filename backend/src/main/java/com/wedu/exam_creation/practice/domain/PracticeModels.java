package com.wedu.exam_creation.practice.domain;

import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

public final class PracticeModels {
    private PracticeModels() {}

    public static final List<String> TYPES = List.of("Nhiều lựa chọn", "Đúng sai", "Trả lời ngắn");

    public record Question(
            String id,
            String type,
            String version,
            ContentDTO question,
            List<ContentDTO> options) {}

    public record Response(
            String questionId, Integer choice, List<Boolean> statements, String text) {}

    public record Answer(
            Integer choice,
            List<Boolean> statements,
            List<String> accepted,
            BigDecimal numericValue,
            BigDecimal tolerance,
            String unit,
            String explanation,
            ContentDTO content) {
        public Answer(
                Integer choice,
                List<Boolean> statements,
                List<String> accepted,
                BigDecimal numericValue,
                BigDecimal tolerance,
                String unit,
                String explanation) {
            this(choice, statements, accepted, numericValue, tolerance, unit, explanation, null);
        }
    }

    public record Score(
            String questionId,
            BigDecimal earned,
            BigDecimal maximum,
            boolean official,
            Answer answer) {}

    public record ShortAnswerEvaluation(
            String questionId,
            String fingerprint,
            String graderVersion,
            boolean accepted,
            String reason,
            String model,
            Instant gradedAt) {}

    public record Result(
            String status,
            @Field(targetType = FieldType.DECIMAL128) BigDecimal total,
            List<Score> scores,
            Instant gradedAt) {}
}
