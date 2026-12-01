package com.wedu.exam_creation.practice.domain;

public class PracticeProcessingException extends RuntimeException {
    private final String attemptId;
    private final String code;

    public PracticeProcessingException(String attemptId, String code, String message) {
        super(message);
        this.attemptId = attemptId;
        this.code = code;
    }

    public String getAttemptId() {
        return attemptId;
    }

    public String getCode() {
        return code;
    }
}
