package com.wedu.exam_creation.ai.usecase;

import com.wedu.exam_creation.ai.dto.AiAgentAnswerGenerationResultDTO;
import com.wedu.exam_creation.ai.dto.AiAgentAnswerRequestDTO;
import com.wedu.exam_creation.ai.properties.AiAgentProperties;
import com.wedu.exam_creation.common.exception.AIGenerationException;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Slf4j
@Service
public class AiAgentAnswerGenerationAdapter {
    static final String INTERNAL_API_KEY_HEADER = "X-Internal-Api-Key";

    private final AiAgentProperties properties;
    private final RestClient restClient;

    @Autowired
    public AiAgentAnswerGenerationAdapter(AiAgentProperties properties) {
        this(properties, buildClient(properties));
    }

    AiAgentAnswerGenerationAdapter(AiAgentProperties properties, RestClient restClient) {
        this.properties = properties;
        this.restClient = restClient;
    }

    private static RestClient buildClient(AiAgentProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        int answerTimeoutMillis = Math.max(1, properties.getAnswerTimeoutSeconds()) * 1000;
        factory.setReadTimeout(answerTimeoutMillis);
        return RestClient.builder().requestFactory(factory).build();
    }

    public AiAgentAnswerGenerationResultDTO generateAnswers(
            List<AiAgentAnswerRequestDTO> requests) {
        if (requests == null || requests.isEmpty()) {
            return new AiAgentAnswerGenerationResultDTO(List.of(), null);
        }
        String baseUrl = properties.getBaseUrl() == null ? "" : properties.getBaseUrl().trim();
        String apiKey =
                properties.getInternalApiKey() == null ? "" : properties.getInternalApiKey().trim();
        if (baseUrl.isEmpty() || apiKey.isEmpty()) {
            throw new AIGenerationException("Chưa cấu hình dịch vụ AI Agent");
        }

        AiAgentAnswerGenerationResultDTO response;
        try {
            response =
                    restClient
                            .post()
                            .uri(baseUrl + "/ai/generate-answers")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header(INTERNAL_API_KEY_HEADER, apiKey)
                            .body(Map.of("requests", requests))
                            .retrieve()
                            .body(AiAgentAnswerGenerationResultDTO.class);
        } catch (RestClientResponseException failure) {
            log.warn(
                    "Không thể gọi AI Agent tạo đáp án; HTTP {}, chi tiết: {}",
                    failure.getStatusCode().value(),
                    AiAgentErrorBodyFormatter.describe(failure));
            throw new AIGenerationException("Không thể gọi dịch vụ tạo đáp án");
        } catch (ResourceAccessException failure) {
            String cause =
                    failure.getCause() == null
                            ? failure.getClass().getSimpleName()
                            : failure.getCause().getClass().getSimpleName();
            log.warn("Không thể gọi AI Agent tạo đáp án; lỗi kết nối/timeout: {}", cause);
            throw new AIGenerationException("Không thể gọi dịch vụ tạo đáp án");
        } catch (Exception failure) {
            log.warn(
                    "Không thể gọi AI Agent tạo đáp án; loại lỗi: {}",
                    failure.getClass().getSimpleName());
            throw new AIGenerationException("Không thể gọi dịch vụ tạo đáp án");
        }

        if (response == null || response.answers() == null) {
            throw new AIGenerationException("AI Agent trả dữ liệu không hợp lệ");
        }
        return response;
    }
}
