package com.wedu.exam_creation.common.dto.exam.response;

import com.wedu.exam_creation.common.dto.question.NewQuestionDTO;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ExamGeneratedDTO {
    private List<ExamQuestionGeneratedDTO> questions;
    private List<String> errors;
    private List<NewQuestionDTO> pendingQuestions = List.of();

    public ExamGeneratedDTO(List<ExamQuestionGeneratedDTO> questions, List<String> errors) {
        this.questions = questions;
        this.errors = errors;
    }
}
