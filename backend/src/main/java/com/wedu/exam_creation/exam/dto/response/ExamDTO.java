package com.wedu.exam_creation.exam.dto.response;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ExamDTO {
    private String id;
    private String name;
    private List<ExamChapterDTO> chapters;
    private Integer questionsCount;
}
