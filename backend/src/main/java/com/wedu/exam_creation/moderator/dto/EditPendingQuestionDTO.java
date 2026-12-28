package com.wedu.exam_creation.moderator.dto;

import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import java.time.Instant;
import java.util.List;
import lombok.Data;

@Data
public class EditPendingQuestionDTO {
    private Instant updatedAt;
    private Long reviewRevision;
    private ContentDTO question;
    private List<ContentDTO> options;
}
