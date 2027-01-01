package com.wedu.exam_creation.practice.usecase;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.practice.PracticeFixtures;
import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.IPracticeRepository;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PracticeJobsTest {
    private final IPracticeRepository repo = mock(IPracticeRepository.class);
    private final PracticeGradingService grading = mock(PracticeGradingService.class);
    private final PracticeJobs jobs = new PracticeJobs(repo, grading);

    @BeforeEach
    void setup() {
        lenient()
                .when(grading.grade(any(), anyList(), any(), anyLong()))
                .thenAnswer(
                        call -> {
                            ExamAttemptEntity value = call.getArgument(0);
                            List<QuestionAnswerEntity> references = call.getArgument(1);
                            return new PracticeRules(new ObjectMapper())
                                    .grade(
                                            PracticeFixtures.withShortGrade(
                                                    value, references, true),
                                            references,
                                            call.getArgument(2));
                        });
    }

    @Test
    @DisplayName("trả về 200 và điểm chính thức khi worker đọc đủ đáp án đã duyệt")
    void test_gradeAttempts_004() {
        ExamAttemptEntity a = PracticeFixtures.attempt();
        when(repo.claimAttempt(any())).thenReturn(a, null);
        for (QuestionAnswerEntity answer : PracticeFixtures.answers(true))
            when(repo.findAnswer(answer.getId())).thenReturn(answer);
        jobs.gradeAttempts();
        verify(repo)
                .finishAttempt(
                        eq("attempt"),
                        eq("claim"),
                        argThat(r -> r.status().equals("OFFICIAL") && r.total().intValue() == 10),
                        isNull(),
                        any());
    }

    @Test
    @DisplayName("trả về 200 và chờ đáp án và không tạo yêu cầu AI khi worker chưa có đủ đáp án")
    void test_gradeAttempts_005() {
        when(repo.claimAttempt(any())).thenReturn(PracticeFixtures.attempt(), null);
        jobs.gradeAttempts();
        verify(repo, never()).ensureAnswer(any());
        verify(repo).finishAttempt(eq("attempt"), eq("claim"), isNull(), anyString(), any());
    }

    @Test
    @DisplayName(
            "trả về 200 và điểm chính thức mới khi đáp án của bài dự kiến đã được sửa và duyệt")
    void test_gradeAttempts_006() {
        ExamAttemptEntity a = PracticeFixtures.attempt();
        List<QuestionAnswerEntity> answers = PracticeFixtures.answers(true);
        answers.get(0).setAnswer(new Answer(0, null, null, null, null, null, "Đã sửa"));
        when(repo.claimAttempt(any())).thenReturn(a, null);
        for (QuestionAnswerEntity answer : answers)
            when(repo.findAnswer(answer.getId())).thenReturn(answer);
        jobs.gradeAttempts();
        verify(repo)
                .finishAttempt(
                        anyString(),
                        anyString(),
                        argThat(
                                r ->
                                        r.total().compareTo(new BigDecimal("5.5")) == 0
                                                && r.status().equals("OFFICIAL")),
                        isNull(),
                        any());
    }

    @Test
    @DisplayName("trả về 200 và điểm cũ được giữ khi AI lỗi trong lần chấm lại")
    void test_gradeAttempts_007() {
        ExamAttemptEntity attempt = PracticeFixtures.attempt();
        List<QuestionAnswerEntity> answers = PracticeFixtures.answers(false);
        Result previous =
                new PracticeRules(new ObjectMapper())
                        .grade(
                                PracticeFixtures.withShortGrade(attempt, answers, true),
                                answers,
                                Instant.EPOCH);
        attempt.setResult(previous);
        when(repo.claimAttempt(any())).thenReturn(attempt, null);
        doThrow(new IllegalStateException())
                .when(grading)
                .grade(any(), anyList(), any(), anyLong());
        jobs.gradeAttempts();
        verify(repo).finishAttempt(eq("attempt"), eq("claim"), isNull(), anyString(), any());
    }
}
