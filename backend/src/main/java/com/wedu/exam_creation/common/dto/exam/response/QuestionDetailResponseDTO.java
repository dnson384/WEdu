package com.wedu.exam_creation.common.dto.exam.response;

import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class QuestionDetailResponseDTO {
    private String id;
    private ContentDTO question;
    private List<ContentDTO> options;
}
