package com.wedu.exam_creation.ai.dto;

import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import java.util.List;
import java.util.Map;

public record AiAgentAnswerRequestDTO(
        String id,
        String type,
        String version,
        ContentDTO question,
        List<ContentDTO> options,
        Map<String, String> imageDataUrls) {}
