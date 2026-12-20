package com.wedu.exam_creation.practice.infrastructure.document;

import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import java.time.Instant;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@Document(collection = "QuestionAnswers")
public class QuestionAnswerDocument {
    @Id private String id;
    private Answer answer;
    private String status;
    private String generationStatus;
    private String source;
    private String model;
    private Instant generatedAt;
    private Instant updatedAt;
    private boolean needsRegrade;
    private String reviewedBy;
    private Instant reviewedAt;
    private String message;
    private Instant claimExpiresAt;
    private String claimToken;
}
