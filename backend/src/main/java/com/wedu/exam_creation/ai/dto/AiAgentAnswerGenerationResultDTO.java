package com.wedu.exam_creation.ai.dto;

import java.util.List;

public record AiAgentAnswerGenerationResultDTO(
        List<AiAgentAnswerItemDTO> answers, AiAgentUsageDTO usage) {}
