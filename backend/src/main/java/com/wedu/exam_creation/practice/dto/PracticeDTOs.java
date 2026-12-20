package com.wedu.exam_creation.practice.dto;

import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Response;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class PracticeDTOs {
    private PracticeDTOs() {}

    public record Prepared(
            String examId,
            String name,
            String version,
            List<Question> questions,
            List<String> reasons) {}

    public record Submission(String version, String idempotencyKey, List<Response> responses) {}

    public record ProcessingError(String attemptId, String code, String message) {}

    public record Review(Instant updatedAt) {}

    public record Edit(Instant updatedAt, Answer answer) {}

    public record Page<T>(List<T> items, long total, int page, int pageSize) {}

    public record AttemptSummary(
            String id,
            String examId,
            String examName,
            Instant submittedAt,
            String status,
            BigDecimal total) {}

    public record AttemptDetail(
            String id,
            String examId,
            String examName,
            Instant submittedAt,
            List<Question> questions,
            List<Response> responses,
            String status,
            Result result,
            String message) {}

    public record AnswerDetail(
            String id,
            Question question,
            Answer answer,
            String status,
            String generationStatus,
            Instant updatedAt,
            String reviewedBy,
            Instant reviewedAt,
            String message) {}
}
