package com.wedu.exam_creation.chapter.domain.entity;

import java.time.Instant;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChapterEntity {
    private String id;
    private String subject;
    private String name;
    private List<LessonDataEntity> lessons;
    private Instant createAt;
    private Instant updatedAt;
}
