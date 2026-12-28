package com.wedu.exam_creation.exam.domain.entity;

import java.time.Instant;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ExamEntity {
    private String id;
    private String userId;
    private String name;
    private List<ChapterExamEntity> chapters;
    private List<QuestionExamEntity> questions;
    private Instant createdAt;
    private Instant updatedAt;
}
