package com.wedu.exam_creation.exporter.dto.request;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class QuestionsSortedData {
    private String questionType;
    private List<QuestionData> questionsData;
}
