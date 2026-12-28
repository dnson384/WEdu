package com.wedu.exam_creation.ai.dto;

import com.wedu.exam_creation.common.dto.ai.response.AIAnswerResponseDTO;

public record AiAgentAnswerItemDTO(String id, AIAnswerResponseDTO answer) {}
