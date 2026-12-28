package com.wedu.exam_creation.common.dto.draft.response;

import java.time.Instant;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class DraftDTO {
    private String id;
    private String userId;
    private String examName;
    private Integer questionsCount;
    private List<String> questionTypes;
    private List<ChapterDraftDTO> chapters;
    private Instant createdAt;
    private Instant updatedAt;
}
