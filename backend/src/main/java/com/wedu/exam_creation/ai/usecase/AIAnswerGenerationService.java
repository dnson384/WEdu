package com.wedu.exam_creation.ai.usecase;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.ai.domain.entity.AiUsageEntity;
import com.wedu.exam_creation.ai.infrastructure.AIImageService;
import com.wedu.exam_creation.ai.properties.DeepSeekProperties;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.exception.BadRequestException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class AIAnswerGenerationService {
    private final DeepSeekProperties properties;
    private final ObjectMapper mapper;
    private final AiUsageService usage;
    private final AIImageService images;
    private final RestClient client;

    @Autowired
    public AIAnswerGenerationService(
            DeepSeekProperties properties,
            ObjectMapper mapper,
            AiUsageService usage,
            AIImageService images) {
        this(properties, mapper, usage, images, client(properties));
    }

    AIAnswerGenerationService(
            DeepSeekProperties p,
            ObjectMapper m,
            AiUsageService u,
            AIImageService i,
            RestClient c) {
        properties = p;
        mapper = m;
        usage = u;
        images = i;
        client = c;
    }

    private static RestClient client(DeepSeekProperties p) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(30000);
        return RestClient.builder()
                .baseUrl(p.getBaseUrl())
                .defaultHeader("Authorization", "Bearer " + p.getApiKey())
                .requestFactory(factory)
                .build();
    }

    JsonNode request(String instruction, String payload, List<ContentDTO> contents) {
        List<Part> parts = new ArrayList<>();
        parts.add(new Part("text", instruction, null));
        parts.add(new Part("text", payload, null));
        int imageCount = 0;
        int encodedSize = 0;
        for (int i = 0; i < contents.size(); i++) {
            ContentDTO content = contents.get(i);
            if (content.getVariables() == null || content.getVariables().getImage() == null)
                continue;
            for (Map.Entry<String, String> image :
                    new TreeMap<>(content.getVariables().getImage()).entrySet()) {
                if (++imageCount > 12)
                    throw new BadRequestException(
                            "Câu có quá nhiều ảnh; cần moderator nhập đáp án");
                String data = images.dataUrl(image.getValue());
                encodedSize += data.length();
                if (encodedSize > 24 * 1024 * 1024)
                    throw new BadRequestException(
                            "Tổng dữ liệu ảnh vượt giới hạn; cần moderator nhập đáp án");
                parts.add(
                        new Part(
                                "text",
                                (i == 0 ? "Câu hỏi" : "Phương án " + (i - 1))
                                        + " / "
                                        + image.getKey(),
                                null));
                parts.add(new Part("image_url", null, new ImageUrl(data)));
            }
        }
        AiUsageEntity started = usage.begin(properties.getModel());
        JsonNode root = null;
        try {
            String response =
                    client.post()
                            .uri("/chat/completions")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(
                                    new Request(
                                            properties.getModel(),
                                            List.of(new Message("user", parts)),
                                            Map.of("type", "json_object"),
                                            0,
                                            4096))
                            .retrieve()
                            .body(String.class);
            root = mapper.readTree(response);
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception invalid) {
            throw new BadRequestException("AI trả dữ liệu không hợp lệ; cần kiểm tra đáp án");
        } finally {
            usage.complete(started, root);
        }
        try {
            JsonNode choice = root.path("choices").path(0);
            if (!"stop".equals(choice.path("finish_reason").asText()))
                throw new BadRequestException("AI chưa trả lời đầy đủ");
            JsonNode result = mapper.readTree(choice.path("message").path("content").asText());
            return result;
        } catch (BadRequestException invalid) {
            throw invalid;
        } catch (Exception invalid) {
            throw new BadRequestException("Đáp án AI không đúng cấu trúc; cần kiểm tra");
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Part(String type, String text, ImageUrl image_url) {}

    public record ImageUrl(String url) {}

    public record Message(String role, List<Part> content) {}

    public record Request(
            String model,
            List<Message> messages,
            Map<String, String> response_format,
            double temperature,
            int max_tokens) {}
}
