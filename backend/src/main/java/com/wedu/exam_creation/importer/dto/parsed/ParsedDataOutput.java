package com.wedu.exam_creation.importer.dto.parsed;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ParsedDataOutput {
    private List<NewQuestionImporterDTO> questions;
    private NewChapterImporterDTO chapter;
}
