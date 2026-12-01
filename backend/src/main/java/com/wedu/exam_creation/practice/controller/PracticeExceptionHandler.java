package com.wedu.exam_creation.practice.controller;

import com.wedu.exam_creation.practice.domain.PracticeProcessingException;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.ProcessingError;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = PracticeController.class)
public class PracticeExceptionHandler {
    @ExceptionHandler(PracticeProcessingException.class)
    public ResponseEntity<ProcessingError> processing(PracticeProcessingException failure) {
        return ResponseEntity.status(503)
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .body(
                        new ProcessingError(
                                failure.getAttemptId(), failure.getCode(), failure.getMessage()));
    }
}
