package com.wedu.exam_creation.chapter.domain.entity;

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
public class BankStatEntity {
    private String exerciseType;

    @Builder.Default private List<String> difficultyLevels = new ArrayList<>();

    @Builder.Default private List<String> learningOutcomes = new ArrayList<>();

    private String questionType;
    private Integer count;
}
