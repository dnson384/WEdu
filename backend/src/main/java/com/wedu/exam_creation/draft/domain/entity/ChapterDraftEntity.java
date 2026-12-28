package com.wedu.exam_creation.draft.domain.entity;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChapterDraftEntity {
    String id;
    String name;
    List<LessonDraftEntity> lessons;
}
