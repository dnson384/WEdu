package com.wedu.exam_creation.questionReview.domain.entity;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QuestionReviewEntity {
    private String id;
    private int regenerationCount;
    private long revision;

    @Builder.Default
    private List<RegeneratedQuestionEntity> regeneratedQuestions = new ArrayList<>();
}
