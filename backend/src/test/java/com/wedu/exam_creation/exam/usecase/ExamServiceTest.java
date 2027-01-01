package com.wedu.exam_creation.exam.usecase;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.wedu.exam_creation.common.dto.exam.response.*;
import com.wedu.exam_creation.common.exception.*;
import java.util.List;
import org.junit.jupiter.api.*;

class ExamServiceTest {
    private final ExamUsecase usecase = mock(ExamUsecase.class);
    private final ExamService service = new ExamService(usecase);

    @Test
    @DisplayName("trả về 200 và chi tiết đề khi usecase tìm thấy đúng owner và examId")
    void test_getExamById_001() {
        ExamDetailDTO result = new ExamDetailDTO("exam", "owner", "Đề", List.of());
        when(usecase.getExamById("owner", "exam")).thenReturn(result);
        assertThat(service.getExamById("owner", "exam")).isSameAs(result);
    }

    @Test
    @DisplayName("trả về 404 và NotFoundException khi đề không thuộc owner")
    void test_getExamById_002() {
        NotFoundException failure = new NotFoundException("Không tồn tại bài kiểm tra");
        when(usecase.getExamById("other", "exam")).thenThrow(failure);
        assertThatThrownBy(() -> service.getExamById("other", "exam")).isSameAs(failure);
    }

    @Test
    @DisplayName("trả về 200 và snapshot khi usecase tìm thấy ma trận của owner")
    void test_getExamMatrixById_003() {
        ExamMatrixDTO result = new ExamMatrixDTO("Đề", List.of(), List.of());
        when(usecase.getExamMatrixById("owner", "exam")).thenReturn(result);
        assertThat(service.getExamMatrixById("owner", "exam")).isSameAs(result);
    }

    @Test
    @DisplayName("trả về 422 và UnprocessableEntityException khi đề thiếu snapshot")
    void test_getExamMatrixById_004() {
        UnprocessableEntityException failure = new UnprocessableEntityException("Thiếu ma trận");
        when(usecase.getExamMatrixById("owner", "exam")).thenThrow(failure);
        assertThatThrownBy(() -> service.getExamMatrixById("owner", "exam")).isSameAs(failure);
    }

    @Test
    @DisplayName("trả về 404 và NotFoundException khi snapshot đề không thuộc owner")
    void test_getExamMatrixById_005() {
        NotFoundException failure = new NotFoundException("Không tồn tại bài kiểm tra");
        when(usecase.getExamMatrixById("other", "exam")).thenThrow(failure);
        assertThatThrownBy(() -> service.getExamMatrixById("other", "exam")).isSameAs(failure);
    }

    @Test
    @DisplayName("trả về 200 và nguồn câu hỏi khi usecase đọc đúng đề thuộc owner")
    void test_getPracticeSource_006() {
        ExamPracticeSourceDTO source = new ExamPracticeSourceDTO("Đề", List.of(), List.of());
        when(usecase.getPracticeSource("owner", "exam")).thenReturn(source);
        assertThat(service.getPracticeSource("owner", "exam")).isSameAs(source);
    }

    @Test
    @DisplayName("trả về 404 và NotFoundException khi không có nguồn đề thuộc owner")
    void test_getPracticeSource_007() {
        when(usecase.getPracticeSource("other", "exam"))
                .thenThrow(new NotFoundException("Không có đề"));
        assertThatThrownBy(() -> service.getPracticeSource("other", "exam"))
                .isInstanceOf(NotFoundException.class);
    }
}
