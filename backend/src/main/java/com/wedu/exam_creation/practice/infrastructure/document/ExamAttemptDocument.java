package com.wedu.exam_creation.practice.infrastructure.document;

import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Response;
import com.wedu.exam_creation.practice.domain.PracticeModels.Score;
import com.wedu.exam_creation.practice.domain.PracticeModels.ShortAnswerEvaluation;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

@Data
@Document(collection = "ExamAttempts")
public class ExamAttemptDocument {
    @Id private String id;

    @Field(targetType = FieldType.OBJECT_ID)
    private String userId;

    @Field(targetType = FieldType.OBJECT_ID)
    private String examId;

    private String examName;
    private String submissionKey;
    private String submissionHash;
    private List<Question> questions;
    private List<Response> responses;
    private Instant submittedAt;
    private String status;
    private String resultId;
    private List<Score> scores;
    private boolean needsRegrade;
    private String message;
    private Instant nextProcessAt;
    private String claimToken;
    private List<ShortAnswerEvaluation> shortAnswerEvaluations = new ArrayList<>();
}
