package com.wedu.exam_creation.common.dto.ai.request;

import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import java.util.List;

public record GenerateAnswerRequestDTO(
        String id, String type, String version, ContentDTO question, List<ContentDTO> options) {}
