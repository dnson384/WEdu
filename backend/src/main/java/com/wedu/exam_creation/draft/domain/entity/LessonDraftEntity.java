package com.wedu.exam_creation.draft.domain.entity;

import com.wedu.exam_creation.common.domain.entity.MatrixDetailItemEntity;
import com.wedu.exam_creation.common.domain.entity.MatrixItemEntity;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LessonDraftEntity {
    String id;
    String name;
    List<MatrixItemEntity> matrix;
    List<MatrixDetailItemEntity> matrixDetails;
}
