package com.wedu.exam_creation.common.dto.ai.request;

import com.wedu.exam_creation.common.dto.ai.response.AIAnswerResponseDTO;

public record GradeShortAnswerRequestDTO(
        GenerateAnswerRequestDTO question,
        AIAnswerResponseDTO reference,
        boolean official,
        String response) {}
