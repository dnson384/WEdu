package com.wedu.exam_creation.draft.domain.payload;

import com.wedu.exam_creation.common.domain.entity.MatrixItemEntity;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class UpdateMatrixPayload {
    private String draftId;
    private String userId;
    private String chapterId;
    private String lessonId;
    private List<MatrixItemEntity> matrix;
}
