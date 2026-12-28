package com.wedu.exam_creation.common.dto.ai.response;

import com.wedu.exam_creation.ai.dto.AiAgentUsageDTO;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AIListQuestionsResponseDTO {
    private List<AIQuestionResponseDTO> questions;
    private AiAgentUsageDTO usage;
}
