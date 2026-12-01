package com.wedu.exam_creation.practice.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.ai.usecase.AIAnswerGenerationService;
import com.wedu.exam_creation.common.dto.ai.request.GenerateAnswerRequestDTO;
import com.wedu.exam_creation.common.dto.ai.response.AIAnswerResponseDTO;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.dto.question.response.VariablesDTO;
import com.wedu.exam_creation.common.exception.AiAccessException;
import com.wedu.exam_creation.common.exception.NotFoundException;
import com.wedu.exam_creation.exam.usecase.ExamTransactionTestSupport;
import com.wedu.exam_creation.practice.PracticeFixtures;
import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.IPracticeRepository;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.PracticeModels.Score;
import com.wedu.exam_creation.practice.domain.PracticeProcessingException;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(10)
class PracticeSubmissionServiceTest {
    private final IPracticeRepository repo = mock(IPracticeRepository.class);
    private final AIAnswerGenerationService ai = mock(AIAnswerGenerationService.class);
    private final ExecutorService executor = mock(ExecutorService.class);
    private final PracticeGradingService grading = mock(PracticeGradingService.class);
    private final PracticeRules rules = new PracticeRules(new ObjectMapper());
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-29T00:00:00Z"), ZoneOffset.UTC);
    private final AtomicLong nanos = new AtomicLong();
    private final Map<String, QuestionAnswerEntity> answers = new HashMap<>();
    private final ExamAttemptEntity attempt = PracticeFixtures.attempt();
    private final PracticeSubmissionService service = service(() -> nanos.addAndGet(50_000_000));

    private PracticeSubmissionService service(Runnable pause) {
        return new PracticeSubmissionService(
                repo, ai, rules, grading, executor, clock, nanos::get, pause);
    }

    @BeforeEach
    void setup() {
        lenient()
                .when(grading.grade(any(), anyList(), any(), anyLong()))
                .thenAnswer(
                        call -> {
                            ExamAttemptEntity value = call.getArgument(0);
                            List<QuestionAnswerEntity> references = call.getArgument(1);
                            return rules.grade(
                                    PracticeFixtures.withShortGrade(value, references, true),
                                    references,
                                    call.getArgument(2));
                        });
        attempt.setStatus("PROCESSING");
        attempt.setClaimToken(null);
        when(repo.findAttempt("owner", "attempt")).thenReturn(attempt);
        when(repo.claimSubmission(eq("owner"), eq("attempt"), any()))
                .thenAnswer(
                        call -> {
                            attempt.setClaimToken("claim");
                            attempt.setStatus("PROCESSING");
                            return attempt;
                        });
        doAnswer(
                        call -> {
                            Question q = call.getArgument(0);
                            answers.computeIfAbsent(
                                    q.id() + ":" + q.version(),
                                    id -> {
                                        QuestionAnswerEntity a = new QuestionAnswerEntity();
                                        a.setId(id);
                                        a.setQuestion(q);
                                        a.setGenerationStatus("QUEUED");
                                        return a;
                                    });
                            return null;
                        })
                .when(repo)
                .ensureAnswer(any());
        when(repo.findAnswer(anyString()))
                .thenAnswer(call -> answers.get(call.getArgument(0, String.class)));
        when(repo.claimAnswer(anyString(), any()))
                .thenAnswer(
                        call -> {
                            QuestionAnswerEntity a = answers.get(call.getArgument(0, String.class));
                            if (a == null || !"QUEUED".equals(a.getGenerationStatus())) return null;
                            a.setGenerationStatus("RUNNING");
                            a.setClaimToken("answer-claim");
                            return a;
                        });
        doAnswer(
                        call -> {
                            QuestionAnswerEntity a = answers.get(call.getArgument(0, String.class));
                            a.setAnswer(call.getArgument(2));
                            a.setGenerationStatus(call.getArgument(3));
                            a.setMessage(call.getArgument(4));
                            a.setStatus(a.getAnswer() == null ? null : "PENDING_REVIEW");
                            a.setRevision(a.getRevision() + 1);
                            a.setClaimToken(null);
                            return null;
                        })
                .when(repo)
                .finishAnswer(anyString(), anyString(), any(), anyString(), any());
        doAnswer(
                        call -> {
                            QuestionAnswerEntity a = answers.get(call.getArgument(0, String.class));
                            if (a != null
                                    && ("FAILED".equals(a.getGenerationStatus())
                                            || "UNKNOWN".equals(a.getGenerationStatus()))
                                    && a.getAnswer() == null) a.setGenerationStatus("QUEUED");
                            return null;
                        })
                .when(repo)
                .retryAnswer(anyString());
        when(ai.generate(any()))
                .thenAnswer(
                        call ->
                                PracticeFixtures.answers(false).stream()
                                        .filter(
                                                a ->
                                                        a.getQuestion()
                                                                .id()
                                                                .equals(
                                                                        call.getArgument(
                                                                                        0,
                                                                                        GenerateAnswerRequestDTO
                                                                                                .class)
                                                                                .id()))
                                        .findFirst()
                                        .map(a -> generated(a.getAnswer()))
                                        .orElseThrow());
        when(executor.submit(ArgumentMatchers.<Callable<AIAnswerResponseDTO>>any()))
                .thenAnswer(
                        call -> {
                            Callable<AIAnswerResponseDTO> work = call.getArgument(0);
                            FutureTask<AIAnswerResponseDTO> future = new FutureTask<>(work);
                            future.run();
                            return future;
                        });
        when(repo.finishAttempt(eq("attempt"), eq("claim"), any(), any(), any()))
                .thenAnswer(
                        call -> {
                            Result result = call.getArgument(2);
                            attempt.setResult(result);
                            attempt.setStatus(result == null ? "WAITING_ANSWERS" : result.status());
                            attempt.setMessage(call.getArgument(3));
                            attempt.setClaimToken(null);
                            return attempt;
                        });
    }

    private AIAnswerResponseDTO generated(Answer answer) {
        return new AIAnswerResponseDTO(
                answer.choice(),
                answer.statements(),
                answer.accepted(),
                answer.numericValue(),
                answer.tolerance(),
                answer.unit(),
                answer.explanation(),
                AnswerContentService.content(answer));
    }

    private void existing(boolean approved) {
        for (QuestionAnswerEntity a : PracticeFixtures.answers(approved)) answers.put(a.getId(), a);
    }

    @Test
    @DisplayName("trả về đủ đáp án và 10 điểm chính thức khi mọi đáp án đã duyệt tồn tại")
    void test_complete_001() {
        existing(true);
        ExamAttemptEntity result = service.complete(attempt, false);
        assertThat(result.getResult().total()).isEqualByComparingTo("10");
        assertThat(result.getStatus()).isEqualTo("OFFICIAL");
        assertThat(result.getResult().scores()).hasSize(3);
        verifyNoInteractions(ai, executor);
    }

    @Test
    @DisplayName(
            "trả về nhãn chính thức và dự kiến riêng từng câu khi đáp án có trạng thái duyệt khác nhau")
    void test_complete_002() {
        existing(false);
        answers.get("mc:v1").setStatus("APPROVED");
        ExamAttemptEntity result = service.complete(attempt, false);
        assertThat(result.getStatus()).isEqualTo("PROVISIONAL");
        assertThat(result.getResult().scores())
                .extracting(Score::official)
                .containsExactly(true, false, false);
        verifyNoInteractions(ai);
    }

    @Test
    @DisplayName("trả về đủ đáp án dự kiến và điểm sau khi AI tạo xong các đáp án thiếu")
    void test_complete_003() {
        ExamAttemptEntity result = service.complete(attempt, false);
        assertThat(result.getResult().scores()).hasSize(3);
        assertThat(result.getStatus()).isEqualTo("PROVISIONAL");
        assertThat(answers.values())
                .allSatisfy(
                        a -> {
                            assertThat(a.getAnswer()).isNotNull();
                            assertThat(a.getStatus()).isEqualTo("PENDING_REVIEW");
                            assertThat(a.getGenerationStatus()).isEqualTo("READY");
                        });
        verify(ai, times(3)).generate(any());
    }

    @Test
    @DisplayName(
            "trả về kết quả và chỉ gọi AI cho câu thiếu khi các câu khác đã có đáp án cùng phiên bản")
    void test_complete_004() {
        existing(false);
        answers.remove("short:v1");
        service.complete(attempt, false);
        verify(ai, times(1)).generate(argThat(q -> q.id().equals("short")));
        verify(repo).claimAnswer(eq("short:v1"), any());
    }

    @Test
    @DisplayName("trả về kết quả dùng chung mà không gọi AI trùng khi request khác đang tạo đáp án")
    void test_complete_005() {
        existing(false);
        QuestionAnswerEntity a = answers.get("mc:v1");
        Answer value = a.getAnswer();
        a.setAnswer(null);
        a.setGenerationStatus("RUNNING");
        PracticeSubmissionService waiting =
                service(
                        () -> {
                            a.setAnswer(value);
                            a.setGenerationStatus("READY");
                        });
        assertThat(waiting.complete(attempt, false).getResult()).isNotNull();
        verifyNoInteractions(ai, executor);
    }

    @Test
    @DisplayName("trả về cùng kết quả đã lưu khi bài nộp đã được xử lý trước đó")
    void test_complete_006() {
        attempt.setResult(existingResult(true));
        attempt.setStatus("OFFICIAL");
        assertThat(service.complete(attempt, true)).isSameAs(attempt);
        verify(repo, never()).claimSubmission(anyString(), anyString(), any());
        verifyNoInteractions(ai);
    }

    @Test
    @DisplayName("trả về cùng kết quả khi request đồng thời hoàn tất trước request đang chờ")
    void test_complete_007() {
        when(repo.claimSubmission(anyString(), anyString(), any())).thenReturn(null);
        PracticeSubmissionService waiting = service(() -> attempt.setResult(existingResult(false)));
        assertThat(waiting.complete(attempt, true).getResult()).isNotNull();
        verifyNoInteractions(ai);
    }

    @Test
    @DisplayName("trả về lỗi và giữ bài đã lưu khi AI không khả dụng mà không tính điểm 0")
    void test_complete_008() {
        doThrow(new IllegalStateException("provider unavailable")).when(ai).generate(any());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        error ->
                                assertThat(((PracticeProcessingException) error).getAttemptId())
                                        .isEqualTo("attempt"));
        assertThat(attempt.getStatus()).isEqualTo("WAITING_ANSWERS");
        assertThat(attempt.getResult()).isNull();
        assertThat(attempt.getResponses()).isEqualTo(PracticeFixtures.responses());
        assertThat(answers.get("mc:v1").getGenerationStatus()).isEqualTo("UNKNOWN");
        verify(ai, times(1)).generate(any());
    }

    @Test
    @DisplayName("trả về mã hết ngân sách và không có tổng điểm khi quyền gọi AI bị chặn")
    void test_complete_009() {
        doThrow(new AiAccessException("AI_BUDGET_EXCEEDED", 429, "Hết ngân sách"))
                .when(ai)
                .generate(any());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        error ->
                                assertThat(((PracticeProcessingException) error).getCode())
                                        .isEqualTo("AI_BUDGET_EXCEEDED"));
        assertThat(attempt.getResult()).isNull();
    }

    @Test
    @DisplayName("trả về điểm sau yêu cầu thử lại rõ ràng khi đáp án trước đó thất bại")
    void test_complete_010() {
        existing(false);
        QuestionAnswerEntity a = answers.get("mc:v1");
        a.setAnswer(null);
        a.setGenerationStatus("FAILED");
        assertThat(service.complete(attempt, true).getResult()).isNotNull();
        verify(ai, times(1)).generate(any());
    }

    @Test
    @DisplayName("trả về lỗi không gọi AI lại tự động khi đáp án dùng chung đang thất bại")
    void test_complete_011() {
        existing(false);
        QuestionAnswerEntity a = answers.get("mc:v1");
        a.setAnswer(null);
        a.setGenerationStatus("FAILED");
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class);
        verifyNoInteractions(ai);
    }

    @Test
    @DisplayName("trả về timeout và hủy future khi thời gian tạo đáp án vượt giới hạn")
    void test_complete_012() {
        CompletableFuture<AIAnswerResponseDTO> timeout =
                new CompletableFuture<>() {
                    @Override
                    public AIAnswerResponseDTO get(long time, TimeUnit unit)
                            throws TimeoutException {
                        throw new TimeoutException("simulated");
                    }
                };
        doReturn(timeout)
                .when(executor)
                .submit(ArgumentMatchers.<Callable<AIAnswerResponseDTO>>any());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class);
        assertThat(timeout.isCancelled()).isTrue();
        assertThat(attempt.getResult()).isNull();
        assertThat(answers.get("mc:v1").getGenerationStatus()).isEqualTo("UNKNOWN");
    }

    @Test
    @DisplayName("trả về trạng thái bận và không gọi AI khi executor đã đầy")
    void test_complete_013() {
        doThrow(new RejectedExecutionException())
                .when(executor)
                .submit(ArgumentMatchers.<Callable<AIAnswerResponseDTO>>any());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class);
        verifyNoInteractions(ai);
        assertThat(answers.get("mc:v1").getGenerationStatus()).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("trả về yêu cầu moderator xử lý thay vì dùng đáp án đã bị đánh dấu cần kiểm tra")
    void test_complete_014() {
        existing(false);
        answers.get("mc:v1").setStatus("NEEDS_ATTENTION");
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class);
        assertThat(attempt.getResult()).isNull();
        verifyNoInteractions(ai);
    }

    @Test
    @DisplayName(
            "trả về lỗi cùng bài đã lưu khi request đồng thời kết thúc thất bại mà không tự gọi AI tiếp")
    void test_complete_015() {
        when(repo.claimSubmission(anyString(), anyString(), any())).thenReturn(null);
        PracticeSubmissionService waiting =
                service(
                        () -> {
                            attempt.setStatus("WAITING_ANSWERS");
                            attempt.setMessage("Provider failed");
                        });
        assertThatThrownBy(() -> waiting.complete(attempt, true))
                .isInstanceOf(PracticeProcessingException.class);
        verifyNoInteractions(ai);
        verify(repo, never()).finishAttempt(anyString(), any(), any(), any(), any());
    }

    @Test
    @DisplayName(
            "trả về trạng thái đang xử lý khi hết thời gian chờ request khác mà không chiếm khóa")
    void test_complete_016() {
        when(repo.claimSubmission(anyString(), anyString(), any())).thenReturn(null);
        PracticeSubmissionService waiting = service(() -> nanos.set(TimeUnit.MINUTES.toNanos(6)));
        assertThatThrownBy(() -> waiting.complete(attempt, true))
                .isInstanceOf(PracticeProcessingException.class);
        verifyNoInteractions(ai);
    }

    @Test
    @DisplayName("trả về lỗi kiểm tra cấu trúc khi AI trả đáp án rỗng mà không đưa vào review")
    void test_complete_017() {
        doReturn(null).when(ai).generate(any());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class);
        assertThat(answers.get("mc:v1").getStatus()).isNull();
        assertThat(attempt.getResult()).isNull();
    }

    @Test
    @DisplayName("trả về NotFoundException khi bài không còn thuộc owner trước lúc xử lý")
    void test_complete_018() {
        when(repo.findAttempt("owner", "attempt")).thenReturn(null);
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(NotFoundException.class);
        verifyNoInteractions(ai);
    }

    @Test
    @DisplayName(
            "trả về kết quả khi request chạy ngoài transaction kể cả caller đang có transaction")
    void test_complete_019() {
        ExamTransactionTestSupport.Transactions manager =
                new ExamTransactionTestSupport.Transactions();
        PracticeSubmissionService proxy =
                ExamTransactionTestSupport.transactional(
                        service, PracticeSubmissionService.class, manager);
        doAnswer(
                        call -> {
                            assertThat(manager.active).isFalse();
                            return PracticeFixtures.answers(false).stream()
                                    .filter(
                                            a ->
                                                    a.getQuestion()
                                                            .id()
                                                            .equals(
                                                                    call.getArgument(
                                                                                    0,
                                                                                    GenerateAnswerRequestDTO
                                                                                            .class)
                                                                            .id()))
                                    .findFirst()
                                    .map(a -> generated(a.getAnswer()))
                                    .orElseThrow();
                        })
                .when(ai)
                .generate(any());
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        status -> {
                            assertThat(proxy.complete(attempt, false).getResult()).isNotNull();
                            assertThat(manager.active).isTrue();
                            status.setRollbackOnly();
                        });
    }

    @Test
    @DisplayName(
            "trả về đủ metadata đáp án khi chuyển snapshot sang DTO AI và kết quả AI về domain")
    void test_complete_020() {
        ExamAttemptEntity completed = service.complete(attempt, false);
        ArgumentCaptor<GenerateAnswerRequestDTO> requests =
                ArgumentCaptor.forClass(GenerateAnswerRequestDTO.class);
        verify(ai, times(3)).generate(requests.capture());
        for (int index = 0; index < attempt.getQuestions().size(); index++) {
            Question question = attempt.getQuestions().get(index);
            GenerateAnswerRequestDTO request = requests.getAllValues().get(index);
            assertThat(request)
                    .isEqualTo(
                            new GenerateAnswerRequestDTO(
                                    question.id(),
                                    question.type(),
                                    question.version(),
                                    question.question(),
                                    question.options()));
            Answer original = PracticeFixtures.answers(false).get(index).getAnswer();
            AIAnswerResponseDTO dto = generated(original);
            assertThat(completed.getResult().scores().get(index).answer())
                    .isEqualTo(
                            new Answer(
                                    dto.choice(),
                                    dto.statements(),
                                    dto.accepted(),
                                    dto.numericValue(),
                                    dto.tolerance(),
                                    dto.unit(),
                                    dto.explanation(),
                                    dto.content()));
        }
    }

    @Test
    @DisplayName("trả về lỗi không lưu điểm khi DTO AI chứa ảnh ngoài snapshot")
    void test_complete_021() {
        AIAnswerResponseDTO invalid =
                new AIAnswerResponseDTO(
                        0,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        new ContentDTO(
                                "<img_0>",
                                new VariablesDTO(Map.of(), Map.of("img_0", "media/foreign.png"))));
        doReturn(invalid).when(ai).generate(any());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        failure ->
                                assertThat(((PracticeProcessingException) failure).getCode())
                                        .isEqualTo("ANSWER_INVALID"));
        assertThat(attempt.getResult()).isNull();
        assertThat(answers.get("mc:v1").getGenerationStatus()).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("trả về lỗi giữ ID bài và không cho điểm 0 khi AI chấm trả lời ngắn thất bại")
    void test_complete_022() {
        for (QuestionAnswerEntity reference : PracticeFixtures.answers(true))
            answers.put(reference.getId(), reference);
        doThrow(
                        new PracticeProcessingException(
                                "attempt", "SHORT_ANSWER_GRADING_UNAVAILABLE", "Chưa thể chấm AI"))
                .when(grading)
                .grade(any(), anyList(), any(), anyLong());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        failure ->
                                assertThat(((PracticeProcessingException) failure).getAttemptId())
                                        .isEqualTo("attempt"));
        assertThat(attempt.getResult()).isNull();
        verify(ai, never()).generate(any());
    }

    private Result existingResult(boolean approved) {
        List<QuestionAnswerEntity> references = PracticeFixtures.answers(approved);
        return rules.grade(
                PracticeFixtures.withShortGrade(attempt, references, true),
                references,
                clock.instant());
    }
}
