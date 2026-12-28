package com.wedu.exam_creation.chapter.domain.entity;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LessonDataEntity {
    private String id;
    private String name;

    @Builder.Default private List<BankStatEntity> bankStats = new ArrayList<>();
}
