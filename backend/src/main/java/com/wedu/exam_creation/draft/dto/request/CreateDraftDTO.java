package com.wedu.exam_creation.draft.dto.request;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreateDraftDTO {
    private Integer questionsCount;
    private String examName;
    private List<String> questionTypes;
}
