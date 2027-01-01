package com.wedu.exam_creation.practice.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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
import com.wedu.exam_creation.common.dto.question.response.VariablesDTO;
import com.wedu.exam_creation.common.exception.AiAccessException;
import com.wedu.exam_creation.common.exception.BadRequestException;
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
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.BeanUtils;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(10)
class PracticeSubmissionServiceTest {
    private final IPracticeRepository repo = mock(IPracticeRepository.class);
    private final AiAgentAnswerGenerationAdapter aiAgent =
            mock(AiAgentAnswerGenerationAdapter.class);
    private final AIImageService images = mock(AIImageService.class);
    private final AiUsageService usage = mock(AiUsageService.class);
    private final DeepSeekProperties modelProperties = new DeepSeekProperties();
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
                repo,
                aiAgent,
                images,
                usage,
                modelProperties,
                rules,
                grading,
                executor,
                clock,
                nanos::get,
                pause);
    }

    @BeforeEach
    void setup() {
        modelProperties.setModel("deepseek-flash");
        lenient().when(usage.begin(anyString())).thenReturn(new AiUsageEntity());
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
                                    q.id(),
                                    id -> {
                                        QuestionAnswerEntity a = new QuestionAnswerEntity();
                                        a.setId(id);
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
                            a.setUpdatedAt(clock.instant());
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
        lenient().when(images.dataUrl(anyString())).thenReturn("data:image/png;base64,aGVsbG8=");
        lenient()
                .when(aiAgent.generateAnswers(anyList()))
                .thenAnswer(
                        call -> {
                            List<AiAgentAnswerRequestDTO> requests = call.getArgument(0);
                            List<AiAgentAnswerItemDTO> items = new ArrayList<>();
                            for (AiAgentAnswerRequestDTO request : requests) {
                                Answer value =
                                        PracticeFixtures.answers(false).stream()
                                                .filter(a -> a.getId().equals(request.id()))
                                                .findFirst()
                                                .orElseThrow()
                                                .getAnswer();
                                items.add(new AiAgentAnswerItemDTO(request.id(), generated(value)));
                            }
                            return new AiAgentAnswerGenerationResultDTO(
                                    items,
                                    new AiAgentUsageDTO("deepseek-flash", 10L, 20L, 30L, 1L, 1));
                        });
        when(executor.submit(ArgumentMatchers.<Callable<AiAgentAnswerGenerationResultDTO>>any()))
                .thenAnswer(
                        call -> {
                            Callable<AiAgentAnswerGenerationResultDTO> work = call.getArgument(0);
                            FutureTask<AiAgentAnswerGenerationResultDTO> future =
                                    new FutureTask<>(work);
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

    private AiAgentAnswerItemDTO validItem(String id) {
        Answer value =
                PracticeFixtures.answers(false).stream()
                        .filter(a -> a.getId().equals(id))
                        .findFirst()
                        .orElseThrow()
                        .getAnswer();
        return new AiAgentAnswerItemDTO(id, generated(value));
    }

    private void existing(boolean approved) {
        for (QuestionAnswerEntity a : PracticeFixtures.answers(approved)) answers.put(a.getId(), a);
    }

    @Test
    @DisplayName("trả về 200 và đủ đáp án và 10 điểm chính thức khi mọi đáp án đã duyệt tồn tại")
    void test_complete_001() {
        existing(true);
        ExamAttemptEntity result = service.complete(attempt, false);
        assertThat(result.getResult().total()).isEqualByComparingTo("10");
        assertThat(result.getStatus()).isEqualTo("OFFICIAL");
        assertThat(result.getResult().scores()).hasSize(3);
        verifyNoInteractions(aiAgent, executor, usage);
    }

    @Test
    @DisplayName(
            "trả về 200 và nhãn chính thức và dự kiến riêng từng câu khi đáp án có trạng thái duyệt khác nhau")
    void test_complete_002() {
        existing(false);
        answers.get("mc").setStatus("APPROVED");
        ExamAttemptEntity result = service.complete(attempt, false);
        assertThat(result.getStatus()).isEqualTo("PROVISIONAL");
        assertThat(result.getResult().scores())
                .extracting(Score::official)
                .containsExactly(true, false, false);
        verifyNoInteractions(aiAgent, usage);
    }

    @Test
    @DisplayName(
            "trả về 200 và đủ đáp án dự kiến và điểm sau khi AI Agent tạo xong một batch đáp án")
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
        verify(aiAgent, times(1)).generateAnswers(anyList());
        verify(usage, times(1)).begin("deepseek-flash");
        verify(usage, times(1)).complete(any(), eq(10L), eq(20L), eq(30L), eq(1L));
    }

    @Test
    @DisplayName(
            "trả về 200 và kết quả và chỉ gửi câu thiếu trong một batch khi các câu khác đã có đáp án cùng phiên bản")
    void test_complete_004() {
        existing(false);
        answers.remove("short");
        service.complete(attempt, false);
        verify(aiAgent, times(1))
                .generateAnswers(
                        argThat(
                                requests ->
                                        requests.size() == 1
                                                && "short".equals(requests.get(0).id())));
        verify(repo).claimAnswer(eq("short"), any());
    }

    @Test
    @DisplayName(
            "trả về 200 và kết quả dùng chung mà không gọi AI trùng khi request khác đang tạo đáp án")
    void test_complete_005() {
        existing(false);
        QuestionAnswerEntity a = answers.get("mc");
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
        verifyNoInteractions(aiAgent, executor, usage);
    }

    @Test
    @DisplayName("trả về 200 và cùng kết quả đã lưu khi bài nộp đã được xử lý trước đó")
    void test_complete_006() {
        attempt.setResult(existingResult(true));
        attempt.setStatus("OFFICIAL");
        assertThat(service.complete(attempt, true)).isSameAs(attempt);
        verify(repo, never()).claimSubmission(anyString(), anyString(), any());
        verifyNoInteractions(aiAgent, usage);
    }

    @Test
    @DisplayName("trả về 200 và cùng kết quả khi request đồng thời hoàn tất trước request đang chờ")
    void test_complete_007() {
        when(repo.claimSubmission(anyString(), anyString(), any())).thenReturn(null);
        PracticeSubmissionService waiting = service(() -> attempt.setResult(existingResult(false)));
        assertThat(waiting.complete(attempt, true).getResult()).isNotNull();
        verifyNoInteractions(aiAgent, usage);
    }

    @Test
    @DisplayName(
            "trả về 503 và lỗi và đánh dấu cả batch UNKNOWN khi AI Agent không khả dụng mà không tính điểm 0")
    void test_complete_008() {
        doThrow(new IllegalStateException("provider unavailable"))
                .when(aiAgent)
                .generateAnswers(anyList());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        error ->
                                assertThat(((PracticeProcessingException) error).getAttemptId())
                                        .isEqualTo("attempt"));
        assertThat(attempt.getStatus()).isEqualTo("WAITING_ANSWERS");
        assertThat(attempt.getResult()).isNull();
        assertThat(attempt.getResponses()).isEqualTo(PracticeFixtures.responses());
        assertThat(answers.values())
                .allSatisfy(a -> assertThat(a.getGenerationStatus()).isEqualTo("UNKNOWN"));
        verify(aiAgent, times(1)).generateAnswers(anyList());
        verify(usage).complete(any(), isNull(), isNull(), isNull(), isNull());
    }

    @Test
    @DisplayName("trả về 503 và mã hết ngân sách và không gọi AI Agent khi quyền gọi AI bị chặn")
    void test_complete_009() {
        doThrow(new AiAccessException("AI_BUDGET_EXCEEDED", 429, "Hết ngân sách"))
                .when(usage)
                .begin(anyString());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        error ->
                                assertThat(((PracticeProcessingException) error).getCode())
                                        .isEqualTo("AI_BUDGET_EXCEEDED"));
        assertThat(attempt.getResult()).isNull();
        assertThat(answers.values())
                .allSatisfy(a -> assertThat(a.getGenerationStatus()).isEqualTo("FAILED"));
        verifyNoInteractions(aiAgent);
    }

    @Test
    @DisplayName("trả về 200 và điểm sau yêu cầu thử lại rõ ràng khi đáp án trước đó thất bại")
    void test_complete_010() {
        existing(false);
        QuestionAnswerEntity a = answers.get("mc");
        a.setAnswer(null);
        a.setGenerationStatus("FAILED");
        assertThat(service.complete(attempt, true).getResult()).isNotNull();
        verify(aiAgent, times(1))
                .generateAnswers(
                        argThat(
                                requests ->
                                        requests.size() == 1 && "mc".equals(requests.get(0).id())));
    }

    @Test
    @DisplayName("trả về 503 và lỗi không gọi AI lại tự động khi đáp án dùng chung đang thất bại")
    void test_complete_011() {
        existing(false);
        QuestionAnswerEntity a = answers.get("mc");
        a.setAnswer(null);
        a.setGenerationStatus("FAILED");
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class);
        verifyNoInteractions(aiAgent, usage);
    }

    @Test
    @DisplayName("trả về 503 và timeout và hủy future khi thời gian tạo đáp án vượt giới hạn")
    void test_complete_012() {
        CompletableFuture<AiAgentAnswerGenerationResultDTO> timeout =
                new CompletableFuture<>() {
                    @Override
                    public AiAgentAnswerGenerationResultDTO get(long time, TimeUnit unit)
                            throws TimeoutException {
                        throw new TimeoutException("simulated");
                    }
                };
        doReturn(timeout)
                .when(executor)
                .submit(ArgumentMatchers.<Callable<AiAgentAnswerGenerationResultDTO>>any());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class);
        assertThat(timeout.isCancelled()).isTrue();
        assertThat(attempt.getResult()).isNull();
        assertThat(answers.values())
                .allSatisfy(a -> assertThat(a.getGenerationStatus()).isEqualTo("UNKNOWN"));
    }

    @Test
    @DisplayName("trả về 503 và trạng thái bận và không gọi AI khi executor đã đầy")
    void test_complete_013() {
        doThrow(new RejectedExecutionException())
                .when(executor)
                .submit(ArgumentMatchers.<Callable<AiAgentAnswerGenerationResultDTO>>any());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class);
        verifyNoInteractions(aiAgent);
        assertThat(answers.values())
                .allSatisfy(a -> assertThat(a.getGenerationStatus()).isEqualTo("FAILED"));
    }

    @Test
    @DisplayName(
            "trả về 503 và yêu cầu moderator xử lý thay vì dùng đáp án đã bị đánh dấu cần kiểm tra khi đáp án dùng chung có trạng thái NEEDS_ATTENTION")
    void test_complete_014() {
        existing(false);
        answers.get("mc").setStatus("NEEDS_ATTENTION");
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class);
        assertThat(attempt.getResult()).isNull();
        verifyNoInteractions(aiAgent, usage);
    }

    @Test
    @DisplayName(
            "trả về 503 và lỗi cùng bài đã lưu khi request đồng thời kết thúc thất bại mà không tự gọi AI tiếp")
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
        verifyNoInteractions(aiAgent, usage);
        verify(repo, never()).finishAttempt(anyString(), any(), any(), any(), any());
    }

    @Test
    @DisplayName(
            "trả về 503 và trạng thái đang xử lý khi hết thời gian chờ request khác mà không chiếm khóa")
    void test_complete_016() {
        when(repo.claimSubmission(anyString(), anyString(), any())).thenReturn(null);
        PracticeSubmissionService waiting = service(() -> nanos.set(TimeUnit.MINUTES.toNanos(6)));
        assertThatThrownBy(() -> waiting.complete(attempt, true))
                .isInstanceOf(PracticeProcessingException.class);
        verifyNoInteractions(aiAgent, usage);
    }

    @Test
    @DisplayName("trả về 503 và lỗi chưa đầy đủ khi AI trả đáp án rỗng mà không đưa vào review")
    void test_complete_017() {
        doReturn(new AiAgentAnswerGenerationResultDTO(List.of(), null))
                .when(aiAgent)
                .generateAnswers(anyList());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        failure ->
                                assertThat(((PracticeProcessingException) failure).getCode())
                                        .isEqualTo("ANSWER_GENERATION_INCOMPLETE"));
        assertThat(answers.values())
                .allSatisfy(
                        a -> {
                            assertThat(a.getStatus()).isNull();
                            assertThat(a.getGenerationStatus()).isEqualTo("FAILED");
                        });
        assertThat(attempt.getResult()).isNull();
    }

    @Test
    @DisplayName("trả về 404 và NotFoundException khi bài không còn thuộc owner trước lúc xử lý")
    void test_complete_018() {
        when(repo.findAttempt("owner", "attempt")).thenReturn(null);
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(NotFoundException.class);
        verifyNoInteractions(aiAgent, usage);
    }

    @Test
    @DisplayName(
            "trả về 200 và kết quả khi request chạy ngoài transaction kể cả caller đang có transaction")
    void test_complete_019() {
        ExamTransactionTestSupport.Transactions manager =
                new ExamTransactionTestSupport.Transactions();
        PracticeSubmissionService proxy =
                ExamTransactionTestSupport.transactional(
                        service, PracticeSubmissionService.class, manager);
        doAnswer(
                        call -> {
                            assertThat(manager.active).isFalse();
                            List<AiAgentAnswerRequestDTO> requests = call.getArgument(0);
                            List<AiAgentAnswerItemDTO> items = new ArrayList<>();
                            for (AiAgentAnswerRequestDTO request : requests) {
                                Answer value =
                                        PracticeFixtures.answers(false).stream()
                                                .filter(a -> a.getId().equals(request.id()))
                                                .findFirst()
                                                .orElseThrow()
                                                .getAnswer();
                                items.add(new AiAgentAnswerItemDTO(request.id(), generated(value)));
                            }
                            return new AiAgentAnswerGenerationResultDTO(items, null);
                        })
                .when(aiAgent)
                .generateAnswers(anyList());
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
            "trả về 200 và đủ metadata đáp án khi chuyển snapshot sang DTO AI và kết quả AI về domain")
    void test_complete_020() {
        ExamAttemptEntity completed = service.complete(attempt, false);
        ArgumentCaptor<List<AiAgentAnswerRequestDTO>> requests = answerRequestsCaptor();
        verify(aiAgent, times(1)).generateAnswers(requests.capture());
        List<AiAgentAnswerRequestDTO> sent = requests.getValue();
        assertThat(sent).hasSize(attempt.getQuestions().size());
        for (int index = 0; index < attempt.getQuestions().size(); index++) {
            Question question = attempt.getQuestions().get(index);
            AiAgentAnswerRequestDTO request = sent.get(index);
            assertThat(request)
                    .isEqualTo(
                            new AiAgentAnswerRequestDTO(
                                    question.id(),
                                    question.type(),
                                    question.version(),
                                    question.question(),
                                    question.options(),
                                    Map.of()));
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
    @DisplayName(
            "trả về 503 và lỗi chưa đầy đủ và chỉ lưu các đáp án hợp lệ khi DTO AI chứa ảnh ngoài snapshot")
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
        doReturn(
                        new AiAgentAnswerGenerationResultDTO(
                                List.of(
                                        new AiAgentAnswerItemDTO("mc", invalid),
                                        validItem("tf"),
                                        validItem("short")),
                                null))
                .when(aiAgent)
                .generateAnswers(anyList());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        failure ->
                                assertThat(((PracticeProcessingException) failure).getCode())
                                        .isEqualTo("ANSWER_GENERATION_INCOMPLETE"));
        assertThat(attempt.getResult()).isNull();
        assertThat(answers.get("mc").getAnswer()).isNull();
        assertThat(answers.get("mc").getGenerationStatus()).isEqualTo("FAILED");
        assertThat(answers.get("tf").getGenerationStatus()).isEqualTo("READY");
        assertThat(answers.get("short").getGenerationStatus()).isEqualTo("READY");
    }

    @Test
    @DisplayName(
            "trả về 503 và lỗi giữ ID bài và không cho điểm 0 khi AI chấm trả lời ngắn thất bại")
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
        verify(aiAgent, never()).generateAnswers(anyList());
    }

    @Test
    @DisplayName("trả về 503 và lỗi chưa đầy đủ và lưu đáp án đã có khi AI Agent thiếu một câu")
    void test_complete_023() {
        doAnswer(
                        call -> {
                            List<AiAgentAnswerRequestDTO> requests = call.getArgument(0);
                            return new AiAgentAnswerGenerationResultDTO(
                                    List.of(
                                            new AiAgentAnswerItemDTO(
                                                    requests.get(0).id(),
                                                    generated(
                                                            PracticeFixtures.answers(false)
                                                                    .get(0)
                                                                    .getAnswer()))),
                                    null);
                        })
                .when(aiAgent)
                .generateAnswers(anyList());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        failure ->
                                assertThat(((PracticeProcessingException) failure).getCode())
                                        .isEqualTo("ANSWER_GENERATION_INCOMPLETE"));
        assertThat(answers.get("mc").getGenerationStatus()).isEqualTo("READY");
        assertThat(answers.get("tf").getGenerationStatus()).isEqualTo("FAILED");
        assertThat(answers.get("short").getGenerationStatus()).isEqualTo("FAILED");
        assertThat(attempt.getResult()).isNull();
    }

    @Test
    @DisplayName("trả về 503 và lỗi chưa đầy đủ và bỏ qua ID trùng khi AI Agent trả trùng câu hỏi")
    void test_complete_024() {
        AIAnswerResponseDTO answer = generated(PracticeFixtures.answers(false).get(0).getAnswer());
        doReturn(
                        new AiAgentAnswerGenerationResultDTO(
                                List.of(
                                        new AiAgentAnswerItemDTO("mc", answer),
                                        new AiAgentAnswerItemDTO("mc", answer),
                                        validItem("tf")),
                                null))
                .when(aiAgent)
                .generateAnswers(anyList());
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        failure ->
                                assertThat(((PracticeProcessingException) failure).getCode())
                                        .isEqualTo("ANSWER_GENERATION_INCOMPLETE"));
        assertThat(answers.get("mc").getGenerationStatus()).isEqualTo("READY");
        assertThat(answers.get("tf").getGenerationStatus()).isEqualTo("READY");
        assertThat(answers.get("short").getAnswer()).isNull();
        assertThat(answers.get("short").getGenerationStatus()).isEqualTo("FAILED");
    }

    @Test
    @DisplayName(
            "trả về 200 và usage tổng hợp được ghi nhận đúng một lần cho cả batch khi hoàn tất bài nộp có nhiều câu hỏi")
    void test_complete_025() {
        service.complete(attempt, false);
        verify(usage, times(1)).begin("deepseek-flash");
        verify(usage, times(1)).complete(any(), eq(10L), eq(20L), eq(30L), eq(1L));
    }

    @Test
    @DisplayName("trả về 200 và kết quả và ghi usage FAILED khi AI Agent không trả usage")
    void test_complete_026() {
        doAnswer(
                        call -> {
                            List<AiAgentAnswerRequestDTO> requests = call.getArgument(0);
                            List<AiAgentAnswerItemDTO> items = new ArrayList<>();
                            for (AiAgentAnswerRequestDTO request : requests) {
                                Answer value =
                                        PracticeFixtures.answers(false).stream()
                                                .filter(a -> a.getId().equals(request.id()))
                                                .findFirst()
                                                .orElseThrow()
                                                .getAnswer();
                                items.add(new AiAgentAnswerItemDTO(request.id(), generated(value)));
                            }
                            return new AiAgentAnswerGenerationResultDTO(items, null);
                        })
                .when(aiAgent)
                .generateAnswers(anyList());
        assertThat(service.complete(attempt, false).getResult()).isNotNull();
        verify(usage).complete(any(), isNull(), isNull(), isNull(), isNull());
    }

    @Test
    @DisplayName(
            "trả về 200 và kết quả kèm data URL ảnh S3 trong request batch tới AI Agent khi câu hỏi có ảnh S3")
    void test_complete_027() {
        for (Question q : attempt.getQuestions())
            q.question().getVariables().setImage(Map.of("img_0", "media/" + q.id() + ".png"));
        service.complete(attempt, false);
        ArgumentCaptor<List<AiAgentAnswerRequestDTO>> captor = answerRequestsCaptor();
        verify(aiAgent).generateAnswers(captor.capture());
        assertThat(captor.getValue())
                .allSatisfy(
                        request ->
                                assertThat(request.imageDataUrls())
                                        .containsEntry(
                                                "media/" + request.id() + ".png",
                                                "data:image/png;base64,aGVsbG8="));
    }

    @Test
    @DisplayName("trả về 503 và lỗi không gọi usage hay AI khi không đọc được ảnh S3")
    void test_complete_028() {
        for (Question q : attempt.getQuestions())
            q.question().getVariables().setImage(Map.of("img_0", "media/bad.png"));
        when(images.dataUrl(anyString())).thenThrow(new BadRequestException("Ảnh lỗi"));
        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        failure ->
                                assertThat(((PracticeProcessingException) failure).getCode())
                                        .isEqualTo("ANSWER_INVALID"));
        verifyNoInteractions(aiAgent, usage);
        assertThat(answers.values())
                .allSatisfy(a -> assertThat(a.getGenerationStatus()).isEqualTo("FAILED"));
    }

    @Test
    @DisplayName(
            "trả về 200 và kết quả khi Future chờ đáp án tối đa 300 giây trong ngân sách request")
    void test_complete_029() {
        class RecordingFuture extends FutureTask<AiAgentAnswerGenerationResultDTO> {
            private long waitedNanos;

            RecordingFuture(Callable<AiAgentAnswerGenerationResultDTO> work) {
                super(work);
            }

            @Override
            public AiAgentAnswerGenerationResultDTO get(long timeout, TimeUnit unit)
                    throws InterruptedException, ExecutionException, TimeoutException {
                waitedNanos = unit.toNanos(timeout);
                return super.get(timeout, unit);
            }
        }
        RecordingFuture[] recorded = new RecordingFuture[1];
        doAnswer(
                        call -> {
                            Callable<AiAgentAnswerGenerationResultDTO> work = call.getArgument(0);
                            RecordingFuture future = new RecordingFuture(work);
                            future.run();
                            recorded[0] = future;
                            return future;
                        })
                .when(executor)
                .submit(ArgumentMatchers.<Callable<AiAgentAnswerGenerationResultDTO>>any());

        assertThat(service.complete(attempt, false).getResult()).isNotNull();
        assertThat(recorded[0].waitedNanos).isEqualTo(TimeUnit.SECONDS.toNanos(300));
    }

    @Test
    @DisplayName(
            "trả về 503 và kết quả và chỉ gửi câu thiếu ở lượt thử lại khi agent trả partial do timeout")
    void test_complete_030() {
        AtomicInteger calls = new AtomicInteger();
        doAnswer(
                        call -> {
                            List<AiAgentAnswerRequestDTO> requests = call.getArgument(0);
                            if (calls.incrementAndGet() == 1) {
                                List<AiAgentAnswerItemDTO> items = new ArrayList<>();
                                List<AiAgentAnswerMissingDTO> missing = new ArrayList<>();
                                for (AiAgentAnswerRequestDTO request : requests) {
                                    if ("short".equals(request.id())) {
                                        missing.add(
                                                new AiAgentAnswerMissingDTO(
                                                        "short",
                                                        "DeepSeek lỗi kết nối/timeout (ReadTimeout)"));
                                    } else {
                                        items.add(validItem(request.id()));
                                    }
                                }
                                return new AiAgentAnswerGenerationResultDTO(items, null, missing);
                            }
                            List<AiAgentAnswerItemDTO> items = new ArrayList<>();
                            for (AiAgentAnswerRequestDTO request : requests) {
                                items.add(validItem(request.id()));
                            }
                            return new AiAgentAnswerGenerationResultDTO(items, null, List.of());
                        })
                .when(aiAgent)
                .generateAnswers(anyList());

        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        failure ->
                                assertThat(((PracticeProcessingException) failure).getCode())
                                        .isEqualTo("ANSWER_GENERATION_INCOMPLETE"));
        assertThat(attempt.getStatus()).isEqualTo("WAITING_ANSWERS");
        assertThat(attempt.getResult()).isNull();
        assertThat(answers.get("mc").getGenerationStatus()).isEqualTo("READY");
        assertThat(answers.get("tf").getGenerationStatus()).isEqualTo("READY");
        assertThat(answers.get("short").getAnswer()).isNull();
        assertThat(answers.get("short").getGenerationStatus()).isEqualTo("UNKNOWN");
        assertThat(answers.get("short").getMessage()).contains("Đã tạo một phần");
        assertThat(answers.get("short").getMessage()).doesNotContain("DeepSeek", "ReadTimeout");

        assertThat(service.complete(attempt, true).getResult()).isNotNull();
        ArgumentCaptor<List<AiAgentAnswerRequestDTO>> captor = answerRequestsCaptor();
        verify(aiAgent, times(2)).generateAnswers(captor.capture());
        assertThat(captor.getAllValues().get(0)).hasSize(3);
        assertThat(captor.getAllValues().get(1))
                .extracting(AiAgentAnswerRequestDTO::id)
                .containsExactly("short");
        assertThat(answers.values())
                .allSatisfy(a -> assertThat(a.getGenerationStatus()).isEqualTo("READY"));
    }

    @Test
    @DisplayName(
            "trả về 503 và lỗi chưa đầy đủ, phân loại UNKNOWN/FAILED theo lý do thiếu đáp án khi agent trả thiếu đáp án")
    void test_complete_031() {
        doReturn(
                        new AiAgentAnswerGenerationResultDTO(
                                List.of(),
                                null,
                                List.of(
                                        new AiAgentAnswerMissingDTO(
                                                "mc", "Hết ngân sách wall-clock của batch"),
                                        new AiAgentAnswerMissingDTO(
                                                "tf", "DeepSeek trả HTTP 502"))))
                .when(aiAgent)
                .generateAnswers(anyList());

        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        failure -> {
                            PracticeProcessingException known =
                                    (PracticeProcessingException) failure;
                            assertThat(known.getCode()).isEqualTo("ANSWER_GENERATION_INCOMPLETE");
                            assertThat(known.getMessage()).contains("Đã tạo một phần");
                            assertThat(known.getMessage()).doesNotContain("wall-clock", "HTTP 502");
                        });
        assertThat(answers.get("mc").getGenerationStatus()).isEqualTo("UNKNOWN");
        assertThat(answers.get("tf").getGenerationStatus()).isEqualTo("FAILED");
        assertThat(answers.get("short").getGenerationStatus()).isEqualTo("FAILED");
        assertThat(attempt.getStatus()).isEqualTo("WAITING_ANSWERS");
        assertThat(attempt.getResult()).isNull();
    }

    @Test
    @DisplayName(
            "trả về 200 và kết quả đầy đủ, bỏ qua ID lạ/trùng từ agent khi agent trả ID trùng hoặc không thuộc đề")
    void test_complete_032() {
        doReturn(
                        new AiAgentAnswerGenerationResultDTO(
                                List.of(
                                        validItem("mc"),
                                        validItem("mc"),
                                        validItem("mc"),
                                        validItem("tf"),
                                        validItem("short")),
                                null,
                                List.of(
                                        new AiAgentAnswerMissingDTO("mc", "DeepSeek trả HTTP 502"),
                                        new AiAgentAnswerMissingDTO("q9", "AI thiếu đáp án"))))
                .when(aiAgent)
                .generateAnswers(anyList());

        assertThat(service.complete(attempt, false).getResult()).isNotNull();
        assertThat(answers.values())
                .allSatisfy(a -> assertThat(a.getGenerationStatus()).isEqualTo("READY"));
    }

    @Test
    @DisplayName(
            "trả về 200 và kết quả chấm điểm khi entity đang claim chưa có updatedAt nhưng bản lưu đã có")
    void test_complete_033() {
        doAnswer(
                        call -> {
                            String id = call.getArgument(0);
                            QuestionAnswerEntity claimed = answers.get(id);
                            QuestionAnswerEntity persisted = new QuestionAnswerEntity();
                            BeanUtils.copyProperties(claimed, persisted);
                            Answer value = call.getArgument(2);
                            persisted.setAnswer(value);
                            persisted.setGenerationStatus(call.getArgument(3));
                            persisted.setMessage(call.getArgument(4));
                            persisted.setStatus(value == null ? null : "PENDING_REVIEW");
                            persisted.setGeneratedAt(value == null ? null : clock.instant());
                            persisted.setUpdatedAt(clock.instant());
                            persisted.setClaimToken(null);
                            answers.put(id, persisted);
                            return null;
                        })
                .when(repo)
                .finishAnswer(anyString(), anyString(), any(), anyString(), any());

        ExamAttemptEntity result = service.complete(attempt, false);

        assertThat(result.getResult()).isNotNull();
        assertThat(result.getResult().scores()).hasSize(3);
        assertThat(result.getResult().total()).isEqualByComparingTo(new BigDecimal("10"));
        assertThat(result.getStatus()).isEqualTo("PROVISIONAL");
        assertThat(answers.values())
                .allSatisfy(a -> assertThat(a.getUpdatedAt()).isEqualTo(clock.instant()));
    }

    @Test
    @DisplayName("trả về 503 và lỗi đọc đáp án có kiểm soát khi bản lưu vừa tạo không đọc lại được")
    void test_complete_034() {
        when(repo.findAnswer(anyString()))
                .thenAnswer(
                        call -> {
                            String id = call.getArgument(0, String.class);
                            QuestionAnswerEntity answer = answers.get(id);
                            if ("short".equals(id)
                                    && answer != null
                                    && "READY".equals(answer.getGenerationStatus())) return null;
                            return answer;
                        });

        assertThatThrownBy(() -> service.complete(attempt, false))
                .isInstanceOf(PracticeProcessingException.class)
                .satisfies(
                        failure -> {
                            PracticeProcessingException known =
                                    (PracticeProcessingException) failure;
                            assertThat(known.getCode()).isEqualTo("ANSWER_UNAVAILABLE");
                            assertThat(known.getMessage()).contains("Chưa thể đọc đáp án");
                        });
        assertThat(attempt.getStatus()).isEqualTo("WAITING_ANSWERS");
        assertThat(attempt.getResult()).isNull();
        assertThat(answers.get("short").getGenerationStatus()).isEqualTo("READY");
        assertThat(answers.get("short").getUpdatedAt()).isEqualTo(clock.instant());
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<List<AiAgentAnswerRequestDTO>> answerRequestsCaptor() {
        return ArgumentCaptor.forClass(
                (Class<List<AiAgentAnswerRequestDTO>>) (Class<?>) List.class);
    }

    private Result existingResult(boolean approved) {
        List<QuestionAnswerEntity> references = PracticeFixtures.answers(approved);
        return rules.grade(
                PracticeFixtures.withShortGrade(attempt, references, true),
                references,
                clock.instant());
    }
}
