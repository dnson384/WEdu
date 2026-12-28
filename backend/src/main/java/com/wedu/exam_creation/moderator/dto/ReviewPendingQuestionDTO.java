package com.wedu.exam_creation.moderator.dto;

import java.time.Instant;
import lombok.Data;

@Data
public class ReviewPendingQuestionDTO {
    private Instant updatedAt;
    private Long reviewRevision;
}
