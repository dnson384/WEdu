package com.wedu.exam_creation.common.dto.exam.response;

import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import java.util.List;

public record ExamPracticeSourceDTO(
        String name, List<String> questionIds, List<QuestionSource> questions) {
    public record QuestionSource(
            String id, String type, String status, ContentDTO question, List<ContentDTO> options) {}
}
