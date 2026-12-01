package com.wedu.exam_creation.common.dto.ai.response;

import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import java.math.BigDecimal;
import java.util.List;

public record AIAnswerResponseDTO(
        Integer choice,
        List<Boolean> statements,
        List<String> accepted,
        BigDecimal numericValue,
        BigDecimal tolerance,
        String unit,
        String explanation,
        ContentDTO content) {}
