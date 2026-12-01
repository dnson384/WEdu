package com.wedu.exam_creation.practice.controller;

import com.wedu.exam_creation.practice.domain.PracticeProcessingException;
import com.wedu.exam_creation.practice.dto.PracticeDTOs;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PracticeExceptionHandlerTest {
    @Test
    @DisplayName("trả về 503 cùng ID bài đã lưu và mã lỗi khi xử lý đáp án thất bại")
    void test_processing_001() {
        org.springframework.http.ResponseEntity<PracticeDTOs.ProcessingError>
                response =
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
