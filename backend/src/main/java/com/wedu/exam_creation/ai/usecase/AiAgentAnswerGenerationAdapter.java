package com.wedu.exam_creation.ai.usecase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.ai.dto.AiAgentAnswerGenerationResultDTO;
import com.wedu.exam_creation.ai.dto.AiAgentAnswerRequestDTO;
import com.wedu.exam_creation.ai.properties.AiAgentProperties;
import com.wedu.exam_creation.common.exception.AIGenerationException;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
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
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final int MAX_LOGGED_MISSING_REASONS = 5;
    private static final int MAX_LOGGED_REASON_LENGTH = 200;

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
                    describeErrorBody(failure));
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

    private static String describeErrorBody(RestClientResponseException failure) {
        String contentType =
                failure.getResponseHeaders() == null
                        ? "không rõ"
                        : String.valueOf(
                                failure.getResponseHeaders().getFirst(HttpHeaders.CONTENT_TYPE));
        String body = failure.getResponseBodyAsString();
        if (body == null || body.isBlank()) {
            return "không có response body (" + contentType + ")";
        }
        try {
            JsonNode root = OBJECT_MAPPER.readTree(body);
            JsonNode detail = root == null ? null : root.get("detail");
            if (detail != null && detail.isObject()) {
                StringBuilder summary = new StringBuilder();
                JsonNode message = detail.get("message");
                if (message != null && message.isTextual()) {
                    summary.append(truncate(message.asText()));
                }
                JsonNode missing = detail.get("missing");
                if (missing != null && missing.isArray()) {
                    int limit = Math.min(missing.size(), MAX_LOGGED_MISSING_REASONS);
                    for (int index = 0; index < limit; index++) {
                        JsonNode item = missing.get(index);
                        JsonNode reason = item == null ? null : item.get("reason");
                        if (reason != null && reason.isTextual()) {
                            if (summary.length() > 0) {
                                summary.append("; ");
                            }
                            summary.append(truncate(reason.asText()));
                        }
                    }
                    if (missing.size() > limit) {
                        summary.append("; ...").append(missing.size() - limit).append(" item khác");
                    }
                }
                if (summary.length() > 0) {
                    return summary.toString();
                }
            }
            if (detail != null && detail.isTextual()) {
                return truncate(detail.asText());
            }
        } catch (Exception ignored) {
            // body không phải JSON contract (ví dụ HTML từ proxy): không log nội dung
        }
        return "body không phải JSON contract (" + contentType + ", " + body.length() + " ký tự)";
    }

    private static String truncate(String value) {
        String clean = value.replaceAll("\\s+", " ").trim();
        return clean.length() <= MAX_LOGGED_REASON_LENGTH
                ? clean
                : clean.substring(0, MAX_LOGGED_REASON_LENGTH) + "...";
    }
}
