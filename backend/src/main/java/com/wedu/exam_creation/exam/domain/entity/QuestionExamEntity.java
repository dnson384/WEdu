package com.wedu.exam_creation.exam.domain.entity;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class QuestionExamEntity {
    private String questionType;
    private String difficultyLevel;
    private List<String> questionIds;
}
