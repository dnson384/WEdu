package com.wedu.exam_creation.practice.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.common.dto.exam.response.ExamPracticeSourceDTO.QuestionSource;
import com.wedu.exam_creation.common.exception.BadRequestException;
import com.wedu.exam_creation.common.exception.ConflictException;
import com.wedu.exam_creation.common.exception.NotFoundException;
import com.wedu.exam_creation.practice.PracticeFixtures;
import com.wedu.exam_creation.practice.domain.IPracticeRepository;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import com.wedu.exam_creation.question.usecase.QuestionService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

class AnswerReviewUsecaseTest {
    private final IPracticeRepository repo = mock(IPracticeRepository.class);
    private final PracticeUsecase practice = mock(PracticeUsecase.class);
    private final AnswerContentService contents = mock(AnswerContentService.class);
    private final QuestionService questions = mock(QuestionService.class);
    private final AnswerReviewUsecase review =
            new AnswerReviewUsecase(
                    repo, new PracticeRules(new ObjectMapper()), practice, contents, questions);
    private final QuestionAnswerEntity answer = PracticeFixtures.answers(false).get(0);

    @BeforeEach
    void setup() {
        when(repo.findAnswer(answer.getId())).thenReturn(answer);
        Question question = PracticeFixtures.questions().get(0);
        when(questions.findPracticeByIds(List.of(answer.getId())))
                .thenReturn(
                        List.of(
                                new QuestionSource(
                                        question.id(),
                                        question.type(),
                                        "APPROVED",
                                        question.question(),
                                        question.options())));
        when(practice.display(any())).thenAnswer(call -> call.getArgument(0));
        when(practice.displayAnswer(any())).thenAnswer(call -> call.getArgument(0));
        when(contents.prepareEdit(any(), any(), any(), any()))
                .thenAnswer(call -> call.getArgument(0));
    }

    @Test
    @DisplayName("trả về 200 và đáp án với câu hỏi hiển thị khi tìm thấy đáp án")
    void test_detail_001() {
        assertThat(review.detail(answer.getId()).answer()).isEqualTo(answer.getAnswer());
    }

    @Test
    @DisplayName("trả về 404 và NotFoundException khi đáp án không tồn tại")
    void test_detail_002() {
        assertThatThrownBy(() -> review.detail("missing")).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ khi sửa đáp án hợp lệ đúng updatedAt")
    void test_edit_003() {
        when(repo.reviseAnswer(
                        eq(answer.getId()),
                        eq(Instant.EPOCH),
                        any(),
                        eq("PENDING_REVIEW"),
                        eq("moderator"),
                        any()))
                .thenReturn(true);
        review.edit(answer.getId(), Instant.EPOCH, answer.getAnswer(), "moderator");
    }

    @Test
    @DisplayName("trả về 409 và ConflictException khi updatedAt cũ hoặc đáp án đã duyệt")
    void test_edit_004() {
        assertThatThrownBy(
                        () ->
                                review.edit(
                                        answer.getId(),
                                        Instant.EPOCH.minusSeconds(1),
                                        answer.getAnswer(),
                                        "moderator"))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ khi duyệt đáp án đã lưu hợp lệ")
    void test_approve_005() {
        when(repo.reviseAnswer(
                        eq(answer.getId()),
                        eq(Instant.EPOCH),
                        any(),
                        eq("APPROVED"),
                        eq("moderator"),
                        any()))
                .thenReturn(true);
        review.approve(answer.getId(), Instant.EPOCH, "moderator");
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi duyệt câu chưa có đáp án")
    void test_approve_006() {
        answer.setAnswer(null);
        assertThatThrownBy(() -> review.approve(answer.getId(), Instant.EPOCH, "moderator"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ khi moderator đánh dấu cần xử lý")
    void test_needsAttention_007() {
        when(repo.reviseAnswer(
                        eq(answer.getId()),
                        eq(Instant.EPOCH),
                        any(),
                        eq("NEEDS_ATTENTION"),
                        eq("moderator"),
                        any()))
                .thenReturn(true);
        review.needsAttention(answer.getId(), Instant.EPOCH, "moderator");
    }

    @Test
    @DisplayName("trả về 200 và danh sách đáp án có phân trang khi moderator đọc hàng chờ")
    void test_list_008() {
        when(repo.listAnswers(0)).thenReturn(List.of(answer));
        when(repo.countAnswers()).thenReturn(1L);
        assertThat(review.list(0).total()).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "trả về 409 và ConflictException và dọn ảnh mới khi updatedAt thay đổi sau lúc tải ảnh")
    void test_edit_009() {
        doAnswer(
                        call -> {
                            List<String> created = call.getArgument(3);
                            created.add("media/answers/new.png");
                            return call.getArgument(0);
                        })
                .when(contents)
                .prepareEdit(any(), any(), any(), any());
        assertThatThrownBy(
                        () ->
                                review.edit(
                                        answer.getId(),
                                        Instant.EPOCH,
                                        answer.getAnswer(),
                                        "moderator"))
                .isInstanceOf(ConflictException.class);
        verify(contents).cleanup(List.of("media/answers/new.png"));
    }

    @Test
    @DisplayName("trả về 409 và ConflictException trước tải ảnh khi đáp án đã duyệt")
    void test_edit_010() {
        answer.setStatus("APPROVED");
        assertThatThrownBy(
                        () ->
                                review.edit(
                                        answer.getId(),
                                        Instant.EPOCH,
                                        answer.getAnswer(),
                                        "moderator"))
                .isInstanceOf(ConflictException.class);
        verifyNoInteractions(contents);
    }

    @Test
    @DisplayName("trả về 500 và lỗi lưu và giữ ảnh khi Mongo không xác định được kết quả ghi")
    void test_edit_011() {
        when(repo.reviseAnswer(
                        eq(answer.getId()),
                        eq(Instant.EPOCH),
                        any(),
                        eq("PENDING_REVIEW"),
                        eq("moderator"),
                        any()))
                .thenThrow(new DataAccessResourceFailureException("unknown write"));
        assertThatThrownBy(
                        () ->
                                review.edit(
                                        answer.getId(),
                                        Instant.EPOCH,
                                        answer.getAnswer(),
                                        "moderator"))
                .isInstanceOf(DataAccessResourceFailureException.class);
        verify(contents, never()).cleanup(any());
    }
}
