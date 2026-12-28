package com.wedu.exam_creation.importer.dto.parsed;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class NewChapterImporterDTO {
    private String name;
    private List<LessonDataImporterDTO> lessons;
}
