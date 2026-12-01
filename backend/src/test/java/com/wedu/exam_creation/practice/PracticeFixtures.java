package com.wedu.exam_creation.practice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.dto.question.response.VariablesDTO;
import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Response;
import com.wedu.exam_creation.practice.domain.PracticeModels.ShortAnswerEvaluation;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import com.wedu.exam_creation.practice.usecase.PracticeRules;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class PracticeFixtures {
    private PracticeFixtures() {}

    public static ContentDTO content() {
        return new ContentDTO("Nội dung", new VariablesDTO());
    }

    public static Question question(String id, String type) {
        return new Question(
                id,
                type,
                "v1",
                content(),
                "Trả lời ngắn".equals(type)
                        ? List.of()
                        : List.of(content(), content(), content(), content()));
    }

    public static List<Question> questions() {
        return List.of(
                question("mc", "Nhiều lựa chọn"),
                question("tf", "Đúng sai"),
                question("short", "Trả lời ngắn"));
    }

    public static List<Response> responses() {
        return List.of(
                new Response("mc", 1, null, null),
                new Response("tf", null, List.of(true, false, true, false), null),
                new Response("short", null, null, "2,5 m"));
    }

    public static List<QuestionAnswerEntity> answers(boolean approved) {
        return questions().stream()
                .map(
                        q -> {
                            QuestionAnswerEntity a = new QuestionAnswerEntity();
                            a.setId(q.id() + ":" + q.version());
                            a.setQuestion(q);
                            a.setStatus(approved ? "APPROVED" : "PENDING_REVIEW");
                            a.setGenerationStatus("READY");
                            a.setRevision(1);
                            a.setAnswer(
                                    switch (q.type()) {
                                        case "Nhiều lựa chọn" ->
                                                new Answer(
                                                        1, null, null, null, null, null, "Đúng B");
                                        case "Đúng sai" ->
                                                new Answer(
                                                        null,
                                                        List.of(true, false, true, false),
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                        "Theo dữ kiện");
                                        default ->
                                                new Answer(
                                                        null,
                                                        null,
                                                        null,
                                                        new BigDecimal("2.5"),
                                                        new BigDecimal("0.01"),
                                                        "m",
                                                        "Theo công thức");
                                    });
                            return a;
                        })
                .toList();
    }

    public static ExamAttemptEntity attempt() {
        ExamAttemptEntity a = new ExamAttemptEntity();
        a.setId("attempt");
        a.setUserId("owner");
        a.setExamId("exam");
        a.setQuestions(questions());
        a.setResponses(responses());
        a.setClaimToken("claim");
        a.setSubmittedAt(Instant.parse("2026-11-29T00:00:00Z"));
        return a;
    }

    public static ExamAttemptEntity withShortGrade(
            ExamAttemptEntity attempt, List<QuestionAnswerEntity> answers, boolean accepted) {
        PracticeRules rules = new PracticeRules(new ObjectMapper());
        attempt.setShortAnswerEvaluations(
                attempt.getQuestions().stream()
                        .filter(q -> "Trả lời ngắn".equals(q.type()))
                        .flatMap(
                                q ->
                                        attempt.getResponses().stream()
                                                .filter(
                                                        r ->
                                                                q.id().equals(r.questionId())
                                                                        && r.text() != null
                                                                        && !r.text().isBlank())
                                                .flatMap(
                                                        r ->
                                                                answers.stream()
                                                                        .filter(
                                                                                a ->
                                                                                        a != null
                                                                                                && a
                                                                                                                .getAnswer()
                                                                                                        != null
                                                                                                && (q
                                                                                                                        .id()
                                                                                                                + ":"
                                                                                                                + q
                                                                                                                        .version())
                                                                                                        .equals(
                                                                                                                a
                                                                                                                        .getId()))
                                                                        .map(
                                                                                a ->
                                                                                        new ShortAnswerEvaluation(
                                                                                                q
                                                                                                        .id(),
                                                                                                rules
                                                                                                        .shortAnswerFingerprint(
                                                                                                                q,
                                                                                                                r,
                                                                                                                a),
                                                                                                "test-grader",
                                                                                                accepted,
                                                                                                "Đánh giá giả lập",
                                                                                                "test-model",
                                                                                                attempt
                                                                                                        .getSubmittedAt()))))
                        .toList());
        return attempt;
    }
}
