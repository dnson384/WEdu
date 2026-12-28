package com.wedu.exam_creation.exam.dto.response;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ExamChapterDTO {
    private String id;
    private List<String> lessonIds;
}
