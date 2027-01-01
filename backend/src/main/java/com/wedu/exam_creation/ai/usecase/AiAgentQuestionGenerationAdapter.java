package com.wedu.exam_creation.ai.usecase;

import com.wedu.exam_creation.ai.dto.AiAgentGenerationResultDTO;
import com.wedu.exam_creation.ai.dto.AiAgentUsageDTO;
import com.wedu.exam_creation.ai.properties.AiAgentProperties;
import com.wedu.exam_creation.common.dto.ai.request.GenerateQuestionRequestDTO;
import com.wedu.exam_creation.common.dto.ai.response.AIListQuestionsResponseDTO;
import com.wedu.exam_creation.common.dto.ai.response.AIQuestionResponseDTO;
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
public class AiAgentQuestionGenerationAdapter {
    static final String INTERNAL_API_KEY_HEADER = "X-Internal-Api-Key";
    private static final int CONNECT_TIMEOUT_MILLIS = 5000;

    private final AiAgentProperties properties;
    private final RestClient restClient;

    @Autowired
    public AiAgentQuestionGenerationAdapter(AiAgentProperties properties) {
        this(properties, buildClient(properties));
    }

    AiAgentQuestionGenerationAdapter(AiAgentProperties properties, RestClient restClient) {
        this.properties = properties;
        this.restClient = restClient;
    }

    private static RestClient buildClient(AiAgentProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
        int timeoutMillis = Math.max(1, properties.getTimeoutSeconds()) * 1000;
        factory.setReadTimeout(timeoutMillis);
        return RestClient.builder().requestFactory(factory).build();
    }

    public AiAgentGenerationResultDTO generateQuestions(List<GenerateQuestionRequestDTO> requests) {
        if (requests == null || requests.isEmpty()) {
            return new AiAgentGenerationResultDTO(List.of(), null);
        }
        String baseUrl = properties.getBaseUrl() == null ? "" : properties.getBaseUrl().trim();
        String apiKey =
                properties.getInternalApiKey() == null ? "" : properties.getInternalApiKey().trim();
        if (baseUrl.isEmpty() || apiKey.isEmpty()) {
            throw new AIGenerationException("Chưa cấu hình dịch vụ AI Agent");
        }

        AIListQuestionsResponseDTO response;
        try {
            response =
                    restClient
                            .post()
                            .uri(baseUrl + "/ai/generate-missing-question")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header(INTERNAL_API_KEY_HEADER, apiKey)
                            .body(Map.of("requests", requests))
                            .retrieve()
                            .body(AIListQuestionsResponseDTO.class);
        } catch (RestClientResponseException failure) {
            log.warn(
                    "Không thể gọi AI Agent sinh câu hỏi; HTTP {}, chi tiết: {}",
                    failure.getStatusCode().value(),
                    AiAgentErrorBodyFormatter.describe(failure));
            throw new AIGenerationException("Không thể gọi dịch vụ sinh câu hỏi");
        } catch (ResourceAccessException failure) {
            String cause =
                    failure.getCause() == null
                            ? failure.getClass().getSimpleName()
                            : failure.getCause().getClass().getSimpleName();
            log.warn("Không thể gọi AI Agent sinh câu hỏi; lỗi kết nối/timeout: {}", cause);
            throw new AIGenerationException("Không thể gọi dịch vụ sinh câu hỏi");
        } catch (Exception failure) {
            log.warn(
                    "Không thể gọi AI Agent sinh câu hỏi; loại lỗi: {}",
                    failure.getClass().getSimpleName());
            throw new AIGenerationException("Không thể gọi dịch vụ sinh câu hỏi");
        }

        if (response == null || response.getQuestions() == null) {
            throw new AIGenerationException("AI Agent trả dữ liệu không hợp lệ");
        }
        List<AIQuestionResponseDTO> questions = response.getQuestions();
        AiAgentUsageDTO usage = response.getUsage();
        return new AiAgentGenerationResultDTO(questions, usage);
    }
}
