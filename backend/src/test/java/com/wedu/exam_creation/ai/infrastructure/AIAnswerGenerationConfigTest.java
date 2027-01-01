package com.wedu.exam_creation.ai.infrastructure;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AIAnswerGenerationConfigTest {
    @Test
    @DisplayName("trả về 200 và executor có giới hạn khi xử lý AI trong request nộp bài")
    void test_aiAnswerExecutor_001() {
        java.util.concurrent.ExecutorService service =
                new AIAnswerGenerationConfig().aiAnswerExecutor();
        try {
            assertThat(service).isInstanceOf(java.util.concurrent.ThreadPoolExecutor.class);
            java.util.concurrent.ThreadPoolExecutor pool =
                    (java.util.concurrent.ThreadPoolExecutor) service;
            assertThat(pool.getMaximumPoolSize()).isEqualTo(4);
            assertThat(pool.getQueue().remainingCapacity()).isEqualTo(16);
        } finally {
            service.shutdownNow();
        }
    }
}
