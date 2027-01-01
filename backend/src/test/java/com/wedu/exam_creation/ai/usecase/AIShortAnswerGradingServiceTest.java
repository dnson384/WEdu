package com.wedu.exam_creation.ai.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.ai.domain.entity.AiUsageEntity;
import com.wedu.exam_creation.ai.infrastructure.AIImageService;
import com.wedu.exam_creation.ai.properties.DeepSeekProperties;
import com.wedu.exam_creation.common.dto.ai.request.GenerateAnswerRequestDTO;
import com.wedu.exam_creation.common.dto.ai.request.GradeShortAnswerRequestDTO;
import com.wedu.exam_creation.common.dto.ai.response.AIAnswerResponseDTO;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.dto.question.response.VariablesDTO;
import com.wedu.exam_creation.common.exception.BadRequestException;
import java.util.List;
import java.util.Map;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

class AIShortAnswerGradingServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final AIAnswerGenerationService provider = mock(AIAnswerGenerationService.class);
    private final DeepSeekProperties properties = new DeepSeekProperties();
    private final AIShortAnswerGradingService service =
            new AIShortAnswerGradingService(provider, mapper, properties);

    private GradeShortAnswerRequestDTO request() {
        return new GradeShortAnswerRequestDTO(
                new GenerateAnswerRequestDTO(
                        "short",
                        "Trả lời ngắn",
                        "v1",
                        new ContentDTO(
                                "Tính vận tốc <math_0>",
                                new VariablesDTO(Map.of("math_0", "v=s/t"), Map.of())),
                        List.of()),
                new AIAnswerResponseDTO(
                        null, null, List.of("2 m/s"), null, null, null, "Lời giải", null),
                true,
                "Vận tốc bằng hai mét trên giây");
    }

    @Test
    @DisplayName("trả về 200 và chấp nhận cùng lý do khi AI xác nhận câu diễn đạt tương đương")
    void test_grade_001() throws Exception {
        properties.setModel("model");
        when(provider.request(anyString(), anyString(), anyList()))
                .thenReturn(mapper.readTree("{\"accepted\":true,\"reason\":\"Tương đương\"}"));
        assertThat(service.grade(request()).accepted()).isTrue();
        assertThat(service.version()).isEqualTo("short-answer-v1:model");
        verify(provider)
                .request(anyString(), ArgumentMatchers.contains("\"official\":true"), anyList());
    }

    @Test
    @DisplayName("trả về 200 và không chấp nhận khi AI kết luận câu trả lời sai ý")
    void test_grade_002() throws Exception {
        when(provider.request(anyString(), anyString(), anyList()))
                .thenReturn(mapper.readTree("{\"accepted\":false,\"reason\":\"Sai bản chất\"}"));
        assertThat(service.grade(request()).accepted()).isFalse();
    }

    @Test
    @DisplayName(
            "trả về 400 và BadRequestException khi AI thiếu kết luận hoặc trả boolean dưới dạng chuỗi")
    void test_grade_003() throws Exception {
        for (String json :
                List.of(
                        "{}",
                        "{\"accepted\":\"false\",\"reason\":\"Lý do\"}",
                        "{\"accepted\":true,\"reason\":\"\"}",
                        "{\"ungradable\":true}")) {
            when(provider.request(anyString(), anyString(), anyList()))
                    .thenReturn(mapper.readTree(json));
            assertThatThrownBy(() -> service.grade(request()))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    @DisplayName(
            "trả về 200 và request đầy đủ công thức ảnh và đáp án chính thức khi gọi provider chấm")
    void test_grade_004() throws Exception {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://ai.invalid");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AiUsageService usage = mock(AiUsageService.class);
        AIImageService images = mock(AIImageService.class);
        properties.setModel("model");
        when(usage.begin("model")).thenReturn(new AiUsageEntity());
        when(images.dataUrl("media/graph.png")).thenReturn("data:image/png;base64,AAAA");
        GradeShortAnswerRequestDTO input = request();
        input.question().question().getVariables().setImage(Map.of("img_0", "media/graph.png"));
        String body =
                mapper.writeValueAsString(
                        Map.of(
                                "choices",
                                List.of(
                                        Map.of(
                                                "finish_reason",
                                                "stop",
                                                "message",
                                                Map.of(
                                                        "content",
                                                        "{\"accepted\":true,\"reason\":\"Đúng\"}")))));
        server.expect(
                        content()
                                .string(
                                        Matchers.allOf(
                                                Matchers.containsString(
                                                        "data:image/png;base64,AAAA"),
                                                Matchers.containsString("v=s/t"),
                                                Matchers.containsString(
                                                        "Vận tốc bằng hai mét trên giây"))))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        AIAnswerGenerationService transport =
                new AIAnswerGenerationService(properties, mapper, usage, images, builder.build());
        assertThat(
                        new AIShortAnswerGradingService(transport, mapper, properties)
                                .grade(input)
                                .accepted())
                .isTrue();
        verify(usage).complete(any(), any());
        server.verify();
    }

    @Test
    @DisplayName("trả về 500 và lỗi dịch vụ và vẫn ghi usage khi provider trả lỗi máy chủ")
    void test_grade_005() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://ai.invalid");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AiUsageService usage = mock(AiUsageService.class);
        properties.setModel("model");
        when(usage.begin("model")).thenReturn(new AiUsageEntity());
        server.expect(content().string(Matchers.containsString("json_object")))
                .andRespond(withServerError());
        AIAnswerGenerationService transport =
                new AIAnswerGenerationService(
                        properties, mapper, usage, mock(AIImageService.class), builder.build());
        assertThatThrownBy(
                        () ->
                                new AIShortAnswerGradingService(transport, mapper, properties)
                                        .grade(request()))
                .isInstanceOf(RestClientResponseException.class);
        verify(usage).complete(any(), ArgumentMatchers.isNull());
        server.verify();
    }
}
