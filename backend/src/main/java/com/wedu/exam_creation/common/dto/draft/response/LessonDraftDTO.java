package com.wedu.exam_creation.common.dto.draft.response;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LessonDraftDTO {
    String id;
    String name;
    List<MatrixItemDTO> matrix;
    List<MatrixDetailItemDTO> matrixDetails;
}
