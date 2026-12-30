package com.wedu.exam_creation.ai.dto;

import java.util.List;

public record AiAgentAnswerGenerationResultDTO(
        List<AiAgentAnswerItemDTO> answers,
        AiAgentUsageDTO usage,
        List<AiAgentAnswerMissingDTO> missing) {
    public AiAgentAnswerGenerationResultDTO(
            List<AiAgentAnswerItemDTO> answers, AiAgentUsageDTO usage) {
        this(answers, usage, List.of());
    }

    public AiAgentAnswerGenerationResultDTO {
        if (missing == null) missing = List.of();
    }
}
