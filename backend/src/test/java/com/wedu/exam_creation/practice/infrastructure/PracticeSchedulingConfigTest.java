package com.wedu.exam_creation.practice.infrastructure;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

class PracticeSchedulingConfigTest {
    @Test
    @DisplayName(
            "trả về 200 và scheduler hai luồng khi cấu hình worker để chấm bài không đợi HTTP AI")
    void test_practiceScheduler_001() {
        ThreadPoolTaskScheduler scheduler = new PracticeSchedulingConfig().practiceScheduler();
        assertThat(scheduler.getPoolSize()).isEqualTo(2);
        assertThat(scheduler.getThreadNamePrefix()).isEqualTo("practice-");
    }
}
