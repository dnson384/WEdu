package com.wedu.exam_creation.practice.infrastructure.document;

import com.wedu.exam_creation.practice.domain.PracticeModels.*;
import java.time.Instant;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@Document(collection = "QuestionAnswers")
public class QuestionAnswerDocument {
    @Id private String id;
    private Question question;
    private Answer answer;
    private String status;
    private String generationStatus;
    private String source;
    private String model;
    private Instant generatedAt;
    private long revision;
    private String reviewedBy;
    private Instant reviewedAt;
    private String message;
    private Instant claimExpiresAt;
    private String claimToken;
}
