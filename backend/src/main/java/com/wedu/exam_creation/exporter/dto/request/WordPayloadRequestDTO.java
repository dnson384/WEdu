package com.wedu.exam_creation.exporter.dto.request;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class WordPayloadRequestDTO {
    private String examName;
    private ImageCacheData imageCache;
    private List<QuestionsSortedData> questionsSorted;
}
