package com.wedu.exam_creation.ai.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "ai.agent")
@Data
public class AiAgentProperties {
    private String baseUrl;
    private String internalApiKey;
    private int timeoutSeconds = 120;
    private int answerTimeoutSeconds = 110;
}
