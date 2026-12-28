package com.wedu.exam_creation.common.dto.draft.response;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChapterDraftDTO {
    String id;
    String name;
    List<LessonDraftDTO> lessons;
}
