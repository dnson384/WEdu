package com.wedu.exam_creation.practice.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.ai.usecase.AIShortAnswerGradingService;
import com.wedu.exam_creation.common.dto.ai.request.GradeShortAnswerRequestDTO;
import com.wedu.exam_creation.common.dto.ai.response.AIShortAnswerGradeDTO;
import com.wedu.exam_creation.practice.PracticeFixtures;
import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.IPracticeRepository;
import com.wedu.exam_creation.practice.domain.PracticeModels.Response;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.PracticeProcessingException;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

class PracticeGradingServiceTest {
    private final IPracticeRepository repo = mock(IPracticeRepository.class);
    private final AIShortAnswerGradingService ai = mock(AIShortAnswerGradingService.class);
    private final ExecutorService executor = mock(ExecutorService.class);
    private final PracticeRules rules = new PracticeRules(new ObjectMapper());
    private final PracticeGradingService service =
            new PracticeGradingService(repo, rules, ai, executor);
    private final ExamAttemptEntity attempt = PracticeFixtures.attempt();
    private final List<QuestionAnswerEntity> answers = PracticeFixtures.answers(true);
    private final Instant now = Instant.parse("2026-12-01T00:00:00Z");

    @BeforeEach
    void setup() {
        when(ai.version()).thenReturn("v1:model");
        when(ai.grade(any())).thenReturn(new AIShortAnswerGradeDTO(true, "Tương đương", "model"));
        when(repo.saveShortAnswerEvaluations(anyString(), anyString(), anyList(), any()))
                .thenReturn(true);
        when(executor.submit(ArgumentMatchers.<Callable<AIShortAnswerGradeDTO>>any()))
                .thenAnswer(
                        call -> {
                            Callable<AIShortAnswerGradeDTO> task = call.getArgument(0);
                            try {
                                return CompletableFuture.completedFuture(task.call());
                            } catch (Exception failure) {
                                return CompletableFuture.failedFuture(failure);
                            }
                        });
    }

    private Result grade() {
        return service.grade(attempt, answers, now, TimeUnit.MINUTES.toNanos(5));
    }

    @Test
    @DisplayName("trả về 200 và đủ điểm khi AI chấp nhận diễn đạt khác theo đáp án chính thức")
    void test_grade_001() {
        attempt.setResponses(List.of(new Response("short", null, null, "Hai mét rưỡi")));
        assertThat(grade().total()).isEqualByComparingTo("1.5");
        ArgumentCaptor<GradeShortAnswerRequestDTO> request =
                ArgumentCaptor.forClass(GradeShortAnswerRequestDTO.class);
        verify(ai).grade(request.capture());
        assertThat(request.getValue().official()).isTrue();
        assertThat(request.getValue().response()).isEqualTo("Hai mét rưỡi");
        assertThat(attempt.getShortAnswerEvaluations())
                .singleElement()
                .satisfies(
                        value -> {
                            assertThat(value.accepted()).isTrue();
                            assertThat(value.reason()).isEqualTo("Tương đương");
                        });
    }

    @Test
    @DisplayName("trả về 200 và điểm dự kiến khi AI chấm theo đáp án chưa duyệt")
    void test_grade_002() {
        answers.get(2).setStatus("PENDING_REVIEW");
        assertThat(grade().status()).isEqualTo("PROVISIONAL");
        verify(ai).grade(ArgumentMatchers.argThat(value -> !value.official()));
    }

    @Test
    @DisplayName("trả về 200 và 0 điểm cho câu ngắn khi AI không chấp nhận dù văn bản trùng đáp án")
    void test_grade_003() {
        when(ai.grade(any())).thenReturn(new AIShortAnswerGradeDTO(false, "Sai đơn vị", "model"));
        assertThat(grade().total()).isEqualByComparingTo("8.5");
        verify(ai).grade(any());
    }

    @Test
    @DisplayName("trả về 200 và điểm từ đánh giá đã lưu khi nộp lại cùng câu trả lời và updatedAt")
    void test_grade_004() {
        assertThat(grade().total()).isEqualByComparingTo("10");
        assertThat(grade().total()).isEqualByComparingTo("10");
        verify(ai, times(1)).grade(any());
        verify(repo, times(1))
                .saveShortAnswerEvaluations(anyString(), anyString(), anyList(), any());
    }

    @Test
    @DisplayName("trả về 200 và đánh giá mới khi đáp án được duyệt với updatedAt mới")
    void test_grade_005() {
        answers.get(2).setStatus("PENDING_REVIEW");
        grade();
        answers.get(2).setStatus("APPROVED");
        answers.get(2).setUpdatedAt(Instant.EPOCH.plusSeconds(1));
        when(ai.grade(any()))
                .thenReturn(new AIShortAnswerGradeDTO(false, "Không đúng chuẩn mới", "model"));
        assertThat(grade().total()).isEqualByComparingTo("8.5");
        assertThat(grade().status()).isEqualTo("OFFICIAL");
        verify(ai, times(2)).grade(any());
    }

    @Test
    @DisplayName("trả về 200 và điểm không có gọi AI khi câu trả lời ngắn bỏ trống")
    void test_grade_006() {
        attempt.setResponses(List.of(new Response("short", null, null, "  ")));
        assertThat(grade().total()).isZero();
        verify(ai, never()).grade(any());
    }

    @Test
    @DisplayName("trả về 200 và chưa hoàn tất khi chưa có đủ đáp án tham chiếu")
    void test_grade_007() {
        assertThat(service.grade(attempt, answers.subList(0, 2), now, 1000)).isNull();
        verify(ai, never()).grade(any());
    }

    @Test
    @DisplayName("trả về 503 và lỗi xử lý giữ ID bài khi dịch vụ AI thất bại")
    void test_grade_008() {
        when(ai.grade(any())).thenThrow(new IllegalStateException("Provider failure"));
        assertThatThrownBy(this::grade).isInstanceOf(PracticeProcessingException.class);
        assertThat(attempt.getShortAnswerEvaluations()).isEmpty();
        verify(repo, never())
                .saveShortAnswerEvaluations(anyString(), anyString(), anyList(), any());
    }

    @Test
    @DisplayName("trả về 503 và lỗi xử lý và hủy tác vụ khi chấm AI vượt thời gian chờ")
    void test_grade_009() throws Exception {
        Future<AIShortAnswerGradeDTO> future = mock(Future.class);
        when(executor.submit(ArgumentMatchers.<Callable<AIShortAnswerGradeDTO>>any()))
                .thenReturn(future);
        when(future.get(ArgumentMatchers.anyLong(), any(TimeUnit.class)))
                .thenThrow(new TimeoutException());
        assertThatThrownBy(this::grade).isInstanceOf(PracticeProcessingException.class);
        verify(future).cancel(true);
    }

    @Test
    @DisplayName("trả về 503 và lỗi xử lý khi token lưu đánh giá đã mất quyền sở hữu")
    void test_grade_010() {
        when(repo.saveShortAnswerEvaluations(anyString(), anyString(), anyList(), any()))
                .thenReturn(false);
        assertThatThrownBy(this::grade).isInstanceOf(PracticeProcessingException.class);
        assertThat(attempt.getShortAnswerEvaluations()).isEmpty();
    }

    @Test
    @DisplayName("trả về 200 và đánh giá mới khi câu trả lời hoặc phiên bản bộ chấm thay đổi")
    void test_grade_011() {
        grade();
        attempt.setResponses(List.of(new Response("short", null, null, "2.50 m")));
        grade();
        when(ai.version()).thenReturn("v2:model");
        grade();
        verify(ai, times(3)).grade(any());
    }

    @Test
    @DisplayName("trả về 503 và lỗi xử lý khi hết ngân sách thời gian trước khi gọi AI")
    void test_grade_012() {
        assertThatThrownBy(() -> service.grade(attempt, answers, now, 0))
                .isInstanceOf(PracticeProcessingException.class);
        verify(ai, never()).grade(any());
    }
}
