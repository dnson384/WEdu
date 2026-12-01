package com.wedu.exam_creation.practice.usecase;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.common.exception.*;
import com.wedu.exam_creation.practice.PracticeFixtures;
import com.wedu.exam_creation.practice.domain.*;
import com.wedu.exam_creation.practice.domain.PracticeModels.*;
import org.junit.jupiter.api.*;

class AnswerReviewUsecaseTest {
    private final IPracticeRepository repo = mock(IPracticeRepository.class);
    private final PracticeUsecase practice = mock(PracticeUsecase.class);
    private final AnswerContentService contents = mock(AnswerContentService.class);
    private final AnswerReviewUsecase review =
            new AnswerReviewUsecase(
                    repo, new PracticeRules(new ObjectMapper()), practice, contents);
    private final QuestionAnswerEntity answer = PracticeFixtures.answers(false).get(0);

    @BeforeEach
    void setup() {
        when(repo.findAnswer(answer.getId())).thenReturn(answer);
        when(practice.display(any())).thenAnswer(call -> call.getArgument(0));
        when(practice.displayAnswer(any())).thenAnswer(call -> call.getArgument(0));
        when(contents.prepareEdit(any(), any(), any(), any()))
                .thenAnswer(call -> call.getArgument(0));
    }

    @Test
    @DisplayName("trả về đáp án với câu hỏi hiển thị khi tìm thấy đáp án")
    void test_detail_001() {
        assertThat(review.detail(answer.getId()).answer()).isEqualTo(answer.getAnswer());
    }

    @Test
    @DisplayName("trả về NotFoundException khi đáp án không tồn tại")
    void test_detail_002() {
        assertThatThrownBy(() -> review.detail("missing")).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("trả về không có ngoại lệ khi sửa đáp án hợp lệ đúng revision")
    void test_edit_003() {
        when(repo.reviseAnswer(
                        eq(answer.getId()),
                        eq(1L),
                        any(),
                        eq("PENDING_REVIEW"),
                        eq("moderator"),
                        any()))
                .thenReturn(true);
        review.edit(answer.getId(), 1, answer.getAnswer(), "moderator");
    }

    @Test
    @DisplayName("trả về ConflictException khi revision cũ hoặc đáp án đã duyệt")
    void test_edit_004() {
        assertThatThrownBy(() -> review.edit(answer.getId(), 0, answer.getAnswer(), "moderator"))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    @DisplayName("trả về không có ngoại lệ khi duyệt đáp án đã lưu hợp lệ")
    void test_approve_005() {
        when(repo.reviseAnswer(
                        eq(answer.getId()), eq(1L), any(), eq("APPROVED"), eq("moderator"), any()))
                .thenReturn(true);
        review.approve(answer.getId(), 1, "moderator");
    }

    @Test
    @DisplayName("trả về BadRequestException khi duyệt câu chưa có đáp án")
    void test_approve_006() {
        answer.setAnswer(null);
        assertThatThrownBy(() -> review.approve(answer.getId(), 1, "moderator"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    @DisplayName("trả về không có ngoại lệ khi moderator đánh dấu cần xử lý")
    void test_needsAttention_007() {
        when(repo.reviseAnswer(
                        eq(answer.getId()),
                        eq(1L),
                        any(),
                        eq("NEEDS_ATTENTION"),
                        eq("moderator"),
                        any()))
                .thenReturn(true);
        review.needsAttention(answer.getId(), 1, "moderator");
    }

    @Test
    @DisplayName("trả về danh sách đáp án có phân trang khi moderator đọc hàng chờ")
    void test_list_008() {
        when(repo.listAnswers(0)).thenReturn(java.util.List.of(answer));
        when(repo.countAnswers()).thenReturn(1L);
        assertThat(review.list(0).total()).isEqualTo(1);
    }

    @Test
    @DisplayName("trả về ConflictException và dọn ảnh mới khi revision thay đổi sau lúc tải ảnh")
    void test_edit_009() {
        doAnswer(
                        call -> {
                            java.util.List<String> created = call.getArgument(3);
                            created.add("media/answers/new.png");
                            return call.getArgument(0);
                        })
                .when(contents)
                .prepareEdit(any(), any(), any(), any());
        assertThatThrownBy(() -> review.edit(answer.getId(), 1, answer.getAnswer(), "moderator"))
                .isInstanceOf(ConflictException.class);
        verify(contents).cleanup(java.util.List.of("media/answers/new.png"));
    }

    @Test
    @DisplayName("trả về ConflictException trước tải ảnh khi đáp án đã duyệt")
    void test_edit_010() {
        answer.setStatus("APPROVED");
        assertThatThrownBy(() -> review.edit(answer.getId(), 1, answer.getAnswer(), "moderator"))
                .isInstanceOf(ConflictException.class);
        verifyNoInteractions(contents);
    }

    @Test
    @DisplayName("trả về lỗi lưu và giữ ảnh khi Mongo không xác định được kết quả ghi")
    void test_edit_011() {
        when(repo.reviseAnswer(
                        eq(answer.getId()),
                        eq(1L),
                        any(),
                        eq("PENDING_REVIEW"),
                        eq("moderator"),
                        any()))
                .thenThrow(
                        new org.springframework.dao.DataAccessResourceFailureException(
                                "unknown write"));
        assertThatThrownBy(() -> review.edit(answer.getId(), 1, answer.getAnswer(), "moderator"))
                .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
        verify(contents, never()).cleanup(any());
    }
}
