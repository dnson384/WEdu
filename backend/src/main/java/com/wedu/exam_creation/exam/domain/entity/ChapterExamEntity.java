package com.wedu.exam_creation.exam.domain.entity;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChapterExamEntity {
    List<LessonExamEntity> lessons;
    private String id;
    private String name;
}
