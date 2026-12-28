package com.wedu.exam_creation.ai.dto;

import com.wedu.exam_creation.common.dto.ai.response.AIQuestionResponseDTO;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiAgentGenerationResultDTO {
    private List<AIQuestionResponseDTO> questions;
    private AiAgentUsageDTO usage;
}
