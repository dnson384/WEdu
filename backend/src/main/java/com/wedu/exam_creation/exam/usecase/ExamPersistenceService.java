package com.wedu.exam_creation.exam.usecase;

import com.wedu.exam_creation.common.dto.question.NewQuestionDTO;
import com.wedu.exam_creation.exam.domain.entity.ExamEntity;
import com.wedu.exam_creation.exam.domain.repository.IExamRepository;
import com.wedu.exam_creation.question.usecase.QuestionService;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ExamPersistenceService {
    private final IExamRepository exams;
    private final QuestionService questions;

    public ExamPersistenceService(IExamRepository exams, QuestionService questions) {
        this.exams = exams;
        this.questions = questions;
    }

    @Transactional(rollbackFor = Exception.class)
    public String save(ExamEntity exam, List<NewQuestionDTO> pendingQuestions) {
        if (!pendingQuestions.isEmpty()) questions.savePendingQuestions(pendingQuestions);
        return exams.saveExam(exam);
    }
}
