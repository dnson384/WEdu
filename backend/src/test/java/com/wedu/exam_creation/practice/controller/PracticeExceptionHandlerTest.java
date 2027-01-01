package com.wedu.exam_creation.practice.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.wedu.exam_creation.practice.domain.PracticeProcessingException;
import com.wedu.exam_creation.practice.dto.PracticeDTOs;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PracticeExceptionHandlerTest {
    @Test
    @DisplayName(
            "trả về 503 và ID bài đã lưu, mã lỗi AI_TIMEOUT cùng header Cache-Control no-store khi xử lý đáp án thất bại")
    void test_processing_001() {
        org.springframework.http.ResponseEntity<PracticeDTOs.ProcessingError> response =
                new PracticeExceptionHandler()
                        .processing(
                                new PracticeProcessingException(
                                        "attempt", "AI_TIMEOUT", "Bài đã lưu"));
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody().attemptId()).isEqualTo("attempt");
        assertThat(response.getBody().code()).isEqualTo("AI_TIMEOUT");
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
    }
}
