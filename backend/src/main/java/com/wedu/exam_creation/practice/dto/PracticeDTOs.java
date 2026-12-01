package com.wedu.exam_creation.practice.dto;

import com.wedu.exam_creation.practice.domain.PracticeModels.*;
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

    public record Revision(long revision) {}

    public record Edit(long revision, Answer answer) {}

    public record Page<T>(List<T> items, long total, int page, int pageSize) {}

    public record AttemptSummary(
            String id,
            String examId,
            String examName,
            Instant submittedAt,
            String status,
            java.math.BigDecimal total) {}

    public record AttemptDetail(
            String id,
            String examId,
            String examName,
            Instant submittedAt,
            List<Question> questions,
            List<Response> responses,
            String status,
            Result result,
            List<Result> history,
            String message) {}

    public record AnswerDetail(
            String id,
            Question question,
            Answer answer,
            String status,
            String generationStatus,
            long revision,
            String reviewedBy,
            Instant reviewedAt,
            String message) {}
}
