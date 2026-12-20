package com.wedu.exam_creation.practice.infrastructure.document;

import java.math.BigDecimal;
import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

@Document(collection = "ExamResults")
public record ExamResultDocument(
        @Id String id,
        @Field(targetType = FieldType.DECIMAL128) BigDecimal totalScore,
        String status,
        Instant gradedAt) {}
