package com.wedu.exam_creation.practice.infrastructure;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration
public class PracticeSchedulingConfig {
    @Bean
    public ThreadPoolTaskScheduler practiceScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("practice-");
        scheduler.setRemoveOnCancelPolicy(true);
        return scheduler;
    }
}
