package com.wedu.exam_creation.practice.domain;

import java.math.BigDecimal;
import java.time.Instant;

public record ExamResultEntity(String id, BigDecimal totalScore, String status, Instant gradedAt) {}
