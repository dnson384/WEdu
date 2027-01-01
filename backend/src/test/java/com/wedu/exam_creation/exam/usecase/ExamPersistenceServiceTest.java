package com.wedu.exam_creation.exam.usecase;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.wedu.exam_creation.common.dto.question.NewQuestionDTO;
import com.wedu.exam_creation.exam.domain.entity.ExamEntity;
import com.wedu.exam_creation.exam.domain.repository.IExamRepository;
import com.wedu.exam_creation.question.usecase.QuestionService;
import java.util.List;
import org.junit.jupiter.api.*;
import org.mockito.InOrder;

class ExamPersistenceServiceTest {
    private final IExamRepository exams = mock(IExamRepository.class);
    private final QuestionService questions = mock(QuestionService.class);
    private final ExamTransactionTestSupport.Transactions transactions =
            new ExamTransactionTestSupport.Transactions();
    private final ExamPersistenceService service =
            ExamTransactionTestSupport.transactional(
                    new ExamPersistenceService(exams, questions),
                    ExamPersistenceService.class,
                    transactions);
    private final ExamEntity exam = new ExamEntity();
    private final List<NewQuestionDTO> pending =
            List.of(NewQuestionDTO.builder().id("507f1f77bcf86cd799439011").build());

    @Test
    @DisplayName(
            "trả về 200 và ID đề sau commit khi câu AI và bản ghi review được lưu trong cùng transaction")
    void test_save_001() {
        doAnswer(
                        call -> {
                            assertThat(transactions.active).isTrue();
                            return null;
                        })
                .when(questions)
                .savePendingQuestions(pending);
        when(exams.saveExam(exam))
                .thenAnswer(
                        call -> {
                            assertThat(transactions.active).isTrue();
                            return "exam";
                        });
        assertThat(service.save(exam, pending)).isEqualTo("exam");
        assertThat(transactions.commits).isEqualTo(1);
        assertThat(transactions.active).isFalse();
        InOrder order = inOrder(questions, exams);
        order.verify(questions).savePendingQuestions(pending);
        order.verify(exams).saveExam(exam);
    }

    @Test
    @DisplayName("trả về 500 và lỗi và rollback transaction khi lưu câu hỏi hoặc review thất bại")
    void test_save_002() {
        doThrow(new IllegalStateException("review failed"))
                .when(questions)
                .savePendingQuestions(pending);
        assertThatThrownBy(() -> service.save(exam, pending))
                .isInstanceOf(IllegalStateException.class);
        assertThat(transactions.rollbacks).isEqualTo(1);
        assertThat(transactions.commits).isZero();
        verifyNoInteractions(exams);
    }

    @Test
    @DisplayName(
            "trả về 500 và lỗi và rollback cùng transaction khi lưu đề thất bại sau bước lưu câu hỏi")
    void test_save_003() {
        when(exams.saveExam(exam)).thenThrow(new IllegalStateException("exam failed"));
        assertThatThrownBy(() -> service.save(exam, pending))
                .isInstanceOf(IllegalStateException.class);
        verify(questions).savePendingQuestions(pending);
        assertThat(transactions.rollbacks).isEqualTo(1);
        assertThat(transactions.commits).isZero();
    }

    @Test
    @DisplayName("trả về 200 và ID đề và không tạo câu hỏi mới khi đề chỉ dùng ngân hàng")
    void test_save_004() {
        when(exams.saveExam(exam)).thenReturn("bank-exam");
        assertThat(service.save(exam, List.of())).isEqualTo("bank-exam");
        verifyNoInteractions(questions);
    }
}
