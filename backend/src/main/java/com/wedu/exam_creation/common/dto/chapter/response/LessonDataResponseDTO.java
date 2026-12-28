package com.wedu.exam_creation.common.dto.chapter.response;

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
public class LessonDataResponseDTO {
    private String id;
    private String name;

    @Builder.Default private List<BankStatResponseDTO> bankStats = new ArrayList<>();
}
