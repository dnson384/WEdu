package com.wedu.exam_creation.practice.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.common.dto.exam.response.ExamPracticeSourceDTO;
import com.wedu.exam_creation.common.dto.exam.response.ExamPracticeSourceDTO.QuestionSource;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.dto.question.response.VariablesDTO;
import com.wedu.exam_creation.common.dto.user.response.CommonUserResponseAllDTO;
import com.wedu.exam_creation.common.exception.BadRequestException;
import com.wedu.exam_creation.common.exception.ConflictException;
import com.wedu.exam_creation.common.exception.ForbiddenException;
import com.wedu.exam_creation.common.exception.NotFoundException;
import com.wedu.exam_creation.exam.usecase.ExamService;
import com.wedu.exam_creation.practice.PracticeFixtures;
import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.IPracticeRepository;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.PracticeProcessingException;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.AttemptDetail;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.Prepared;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.Submission;
import com.wedu.exam_creation.storage.service.S3Service;
import com.wedu.exam_creation.user.usecase.UserService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class PracticeUsecaseTest {
    private final IPracticeRepository repo = mock(IPracticeRepository.class);
    private final ExamService exams = mock(ExamService.class);
    private final UserService users = mock(UserService.class);
    private final PracticeRules rules = new PracticeRules(new ObjectMapper());
    private final S3Service storage = mock(S3Service.class);
    private final PracticeSubmissionService submissions = mock(PracticeSubmissionService.class);
    private final AnswerContentService contents = mock(AnswerContentService.class);
    private final PracticeUsecase usecase =
            new PracticeUsecase(repo, exams, users, rules, storage, submissions, contents);
    private CommonUserResponseAllDTO user;
    private List<QuestionSource> source;

    @BeforeEach
    void setup() {
        when(contents.display(any())).thenAnswer(call -> call.getArgument(0));
        user = new CommonUserResponseAllDTO();
        user.setRole("ROLE_TEACHER");
        user.setAccountType("PLUS");
        user.setIsActive(true);
        when(users.findById("owner")).thenReturn(user);
        source =
                new ArrayList<>(
                        PracticeFixtures.questions().stream()
                                .map(
                                        q ->
                                                new QuestionSource(
                                                        q.id(),
                                                        q.type(),
                                                        "APPROVED",
                                                        q.question(),
                                                        q.options()))
                                .toList());
        when(exams.getPracticeSource("owner", "exam"))
                .thenAnswer(
                        call ->
                                new ExamPracticeSourceDTO(
                                        "Đề", List.of("mc", "tf", "short"), source));
        when(repo.insertAttempt(any())).thenAnswer(call -> call.getArgument(0));
        when(submissions.complete(any(), anyBoolean()))
                .thenAnswer(
                        call -> {
                            ExamAttemptEntity completed = new ExamAttemptEntity();
                            org.springframework.beans.BeanUtils.copyProperties(
                                    call.getArgument(0), completed);
                            completed.setResult(
                                    rules.grade(
                                            PracticeFixtures.attempt(),
                                            PracticeFixtures.answers(false),
                                            Instant.EPOCH));
                            completed.setStatus("PROVISIONAL");
                            return completed;
                        });
    }

    @Test
    @DisplayName(
            "trả về 200 và đề đủ điều kiện không kèm đáp án khi giáo viên PLUS sở hữu đề hợp lệ")
    void test_prepare_001() {
        Prepared p = usecase.prepare("owner", "exam");
        assertThat(p.reasons()).isEmpty();
        assertThat(p.questions()).hasSize(3);
        verifyNoInteractions(repo);
    }

    @Test
    @DisplayName("trả về 200 và lý do khóa khi câu chờ duyệt cần cân nhắc hoặc thiếu trạng thái")
    void test_prepare_002() {
        for (String status : Arrays.asList("PENDING_REVIEW", "NEEDS_CONSIDERATION", null)) {
            QuestionSource q = source.get(0);
            source.set(0, new QuestionSource(q.id(), q.type(), status, q.question(), q.options()));
            assertThat(usecase.prepare("owner", "exam").reasons())
                    .anyMatch(reason -> reason.contains("chưa được xác nhận"));
        }
    }

    @Test
    @DisplayName("trả về 200 và lý do khóa khi tài khoản FREE hoặc đề thiếu loại câu")
    void test_prepare_003() {
        user.setAccountType("FREE");
        QuestionSource q = source.get(0);
        source.set(
                0, new QuestionSource(q.id(), "Đúng sai", q.status(), q.question(), q.options()));
        assertThat(usecase.prepare("owner", "exam").reasons()).hasSize(2);
    }

    @Test
    @DisplayName("trả về 200 và mã lượt làm và snapshot khi nộp bài hợp lệ")
    void test_submit_004() {
        Prepared p = usecase.prepare("owner", "exam");
        AttemptDetail result =
                usecase.submit(
                        "owner",
                        "exam",
                        new Submission(
                                p.version(), "1234567890123456", PracticeFixtures.responses()));
        ArgumentCaptor<ExamAttemptEntity> saved = ArgumentCaptor.forClass(ExamAttemptEntity.class);
        verify(repo).insertAttempt(saved.capture());
        assertThat(result.id()).isEqualTo(saved.getValue().getId());
        assertThat(saved.getValue().getStatus()).isEqualTo("PROCESSING");
        assertThat(saved.getValue().getUserId()).isEqualTo("owner");
        verify(repo, never()).ensureAnswer(any());
    }

    @Test
    @DisplayName("trả về 409 và ConflictException khi nội dung câu hỏi thay đổi trước khi nộp")
    void test_submit_005() {
        Prepared p = usecase.prepare("owner", "exam");
        source.get(0).question().setTemplate("Nội dung mới");
        assertThatThrownBy(
                        () ->
                                usecase.submit(
                                        "owner",
                                        "exam",
                                        new Submission(p.version(), "1234567890123456", List.of())))
                .isInstanceOf(ConflictException.class);
        verify(repo, never()).insertAttempt(any());
    }

    @Test
    @DisplayName("trả về 403 và ForbiddenException khi FREE hoặc PLUS đã hết hạn nộp bài")
    void test_submit_006() {
        user.setAccountType("FREE");
        assertThatThrownBy(
                        () ->
                                usecase.submit(
                                        "owner",
                                        "exam",
                                        new Submission("v", "1234567890123456", List.of())))
                .isInstanceOf(ForbiddenException.class);
        user.setAccountType("PLUS");
        user.setPlusExpiresAt(Instant.EPOCH);
        assertThatThrownBy(
                        () ->
                                usecase.submit(
                                        "owner",
                                        "exam",
                                        new Submission("v", "1234567890123456", List.of())))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("trả về 200 và cùng mã lượt làm khi gửi lại cùng bài bằng cùng khóa")
    void test_submit_007() {
        Submission input = new Submission("v", "1234567890123456", List.of());
        ExamAttemptEntity old = PracticeFixtures.attempt();
        old.setSubmissionHash(rules.fingerprint(List.of("exam", input)));
        when(repo.findSubmission("owner", input.idempotencyKey())).thenReturn(old);
        assertThat(usecase.submit("owner", "exam", input).id()).isEqualTo("attempt");
        verify(repo, never()).insertAttempt(any());
    }

    @Test
    @DisplayName("trả về 409 và ConflictException khi cùng khóa được dùng cho bài khác")
    void test_submit_008() {
        ExamAttemptEntity old = PracticeFixtures.attempt();
        old.setSubmissionHash("other");
        when(repo.findSubmission(anyString(), anyString())).thenReturn(old);
        assertThatThrownBy(
                        () ->
                                usecase.submit(
                                        "owner",
                                        "exam",
                                        new Submission("v", "1234567890123456", List.of())))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    @DisplayName("trả về 404 và NotFoundException khi đọc lượt làm không thuộc owner")
    void test_detail_009() {
        assertThatThrownBy(() -> usecase.detail("other", "attempt"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("trả về 200 và lịch sử snapshot khi đề gốc đã bị xóa và PLUS hết hạn")
    void test_detail_010() {
        user.setAccountType("FREE");
        when(repo.findAttempt("owner", "attempt")).thenReturn(PracticeFixtures.attempt());
        assertThat(usecase.detail("owner", "attempt").questions()).hasSize(3);
        verifyNoInteractions(exams);
    }

    @Test
    @DisplayName("trả về 200 và trang lịch sử rỗng khi người dùng chưa nộp bài")
    void test_history_011() {
        when(repo.listAttempts("owner", null, 0)).thenReturn(List.of());
        assertThat(usecase.history("owner", null, 0).items()).isEmpty();
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi chỉ số trang âm")
    void test_history_012() {
        assertThatThrownBy(() -> usecase.history("owner", null, -1))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    @DisplayName(
            "trả về 200 và không có ngoại lệ khi PLUS thử lại đáp án thiếu của bài thuộc sở hữu")
    void test_retry_013() {
        when(repo.findAttempt("owner", "attempt")).thenReturn(PracticeFixtures.attempt());
        usecase.retry("owner", "attempt");
        verify(submissions).complete(any(ExamAttemptEntity.class), eq(true));
    }

    @Test
    @DisplayName("trả về 503 và lỗi có mã lượt làm sau khi đã lưu snapshot nếu tạo đáp án thất bại")
    void test_submit_014() {
        Prepared p = usecase.prepare("owner", "exam");
        doAnswer(
                        call -> {
                            ExamAttemptEntity a = call.getArgument(0);
                            throw new PracticeProcessingException(
                                    a.getId(), "AI_TIMEOUT", "Bài đã lưu");
                        })
                .when(submissions)
                .complete(any(), eq(false));
        assertThatThrownBy(
                        () ->
                                usecase.submit(
                                        "owner",
                                        "exam",
                                        new Submission(
                                                p.version(),
                                                "1234567890123456",
                                                PracticeFixtures.responses())))
                .isInstanceOf(PracticeProcessingException.class);
        InOrder order = inOrder(repo, submissions);
        order.verify(repo).insertAttempt(any());
        order.verify(submissions).complete(any(), eq(false));
    }

    @Test
    @DisplayName(
            "trả về 403 và ForbiddenException mà không gọi tạo đáp án khi tài khoản FREE thử lại")
    void test_retry_015() {
        user.setAccountType("FREE");
        assertThatThrownBy(() -> usecase.retry("owner", "attempt"))
                .isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(submissions);
    }

    @Test
    @DisplayName("trả về 200 và nội dung đã chuyển đổi ở điểm hiện tại và lịch sử khi đọc bài nộp")
    void test_detail_016() {
        ExamAttemptEntity attempt = PracticeFixtures.attempt();
        Result saved =
                rules.grade(
                        PracticeFixtures.withShortGrade(
                                attempt, PracticeFixtures.answers(false), true),
                        PracticeFixtures.answers(false),
                        Instant.EPOCH);
        attempt.setResult(saved);

        Answer displayed =
                AnswerContentService.withContent(
                        saved.scores().get(0).answer(),
                        new ContentDTO("Hiển thị", new VariablesDTO()));
        doReturn(displayed).when(contents).display(saved.scores().get(0).answer());
        when(repo.findAttempt("owner", "attempt")).thenReturn(attempt);
        AttemptDetail detail = usecase.detail("owner", "attempt");
        assertThat(detail.result().scores().get(0).answer()).isEqualTo(displayed);
        assertThat(attempt.getResult()).isSameAs(saved);
        assertThat(saved.scores().get(0).answer().content()).isNull();
    }
}
