package com.wedu.exam_creation.ai.usecase;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.ai.domain.entity.AiUsageEntity;
import com.wedu.exam_creation.ai.infrastructure.AIImageService;
import com.wedu.exam_creation.ai.properties.DeepSeekProperties;
import com.wedu.exam_creation.common.dto.ai.request.GenerateAnswerRequestDTO;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.dto.question.response.VariablesDTO;
import com.wedu.exam_creation.common.exception.BadRequestException;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AIAnswerGenerationServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final AiUsageService usage = mock(AiUsageService.class);
    private final AIImageService images = mock(AIImageService.class);
    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://ai.invalid");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private AIAnswerGenerationService service;

    @BeforeEach
    void setup() {
        DeepSeekProperties p = new DeepSeekProperties();
        p.setModel("deepseek-flash");
        when(usage.begin(anyString())).thenReturn(new AiUsageEntity());
        service = new AIAnswerGenerationService(p, mapper, usage, images, builder.build());
    }

    private GenerateAnswerRequestDTO question() {
        return new GenerateAnswerRequestDTO(
                "question",
                "Nhiều lựa chọn",
                "version",
                new ContentDTO("Câu hỏi", new VariablesDTO()),
                java.util.List.of(
                        new ContentDTO("A", new VariablesDTO()),
                        new ContentDTO("B", new VariablesDTO())));
    }

    private String response(String answer) throws Exception {
        return mapper.writeValueAsString(
                Map.of(
                        "choices",
                        java.util.List.of(
                                Map.of(
                                        "finish_reason",
                                        "stop",
                                        "message",
                                        Map.of("content", answer)))));
    }

    @Test
    @DisplayName("trả về đáp án hợp lệ và ghi usage khi AI trả JSON đúng cấu trúc")
    void test_generate_001() throws Exception {
        server.expect(requestTo("https://ai.invalid/chat/completions"))
                .andRespond(
                        withSuccess(
                                response(
                                        "{\"answer\":{\"choice\":1,\"content\":{\"template\":\"Áp dụng <math_0>\",\"variables\":{\"math\":{\"math_0\":\"F=ma\"},\"image\":{}}}}}"),
                                MediaType.APPLICATION_JSON));
        assertThat(service.generate(question()).choice()).isEqualTo(1);
        verify(usage).complete(any(), notNull());
        server.verify();
    }

    @Test
    @DisplayName("trả về request có ảnh thực khi câu hỏi chứa ảnh S3")
    void test_generate_002() throws Exception {
        GenerateAnswerRequestDTO q = question();
        q.question().getVariables().setImage(Map.of("img_0", "media/graph.png"));
        when(images.dataUrl("media/graph.png")).thenReturn("data:image/png;base64,AAAA");
        server.expect(
                        content()
                                .string(
                                        org.hamcrest.Matchers.containsString(
                                                "data:image/png;base64,AAAA")))
                .andRespond(
                        withSuccess(
                                response(
                                        "{\"answer\":{\"choice\":0,\"content\":{\"template\":\"Đọc <img_0>\",\"variables\":{\"math\":{},\"image\":{\"img_0\":\"media/graph.png\"}}}}}"),
                                MediaType.APPLICATION_JSON));
        assertThat(service.generate(q).choice()).isZero();
        server.verify();
    }

    @Test
    @DisplayName("trả về BadRequestException khi AI không đọc được dữ kiện")
    void test_generate_003() throws Exception {
        server.expect(anything())
                .andRespond(
                        withSuccess(
                                response("{\"unanswerable\":true}"), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> service.generate(question()))
                .isInstanceOf(BadRequestException.class);
        verify(usage).complete(any(), notNull());
    }

    @Test
    @DisplayName("trả về lỗi trước gọi AI khi không đọc được ảnh")
    void test_generate_004() {
        GenerateAnswerRequestDTO q = question();
        q.options().get(0).getVariables().setImage(Map.of("img_0", "media/bad.png"));
        when(images.dataUrl(anyString())).thenThrow(new BadRequestException("Ảnh lỗi"));
        assertThatThrownBy(() -> service.generate(q)).isInstanceOf(BadRequestException.class);
        verifyNoInteractions(usage);
    }

    @Test
    @DisplayName("trả về BadRequestException và vẫn ghi usage khi AI trả JSON sai")
    void test_generate_005() {
        server.expect(anything()).andRespond(withSuccess("not json", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> service.generate(question()))
                .isInstanceOf(BadRequestException.class);
        verify(usage).complete(any(), isNull());
    }

    @Test
    @DisplayName("trả về lỗi kết nối và ghi usage unknown khi dịch vụ AI timeout")
    void test_generate_006() {
        server.expect(anything())
                .andRespond(withException(new java.net.SocketTimeoutException("timeout")));
        assertThatThrownBy(() -> service.generate(question()))
                .isInstanceOf(org.springframework.web.client.ResourceAccessException.class);
        verify(usage).complete(any(), isNull());
    }

    @Test
    @DisplayName("trả về BadRequestException khi AI vẫn trả lời giải chuỗi theo contract cũ")
    void test_generate_007() throws Exception {
        server.expect(anything())
                .andRespond(
                        withSuccess(
                                response("{\"answer\":{\"choice\":0,\"explanation\":\"Cũ\"}}"),
                                MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> service.generate(question()))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    @DisplayName("trả về DTO giữ nguyên key ảnh khi practice cần kiểm tra ảnh thuộc snapshot")
    void test_generate_008() throws Exception {
        String answer =
                "{\"answer\":{\"choice\":0,\"content\":{\"template\":\"<img_0>\",\"variables\":{\"image\":{\"img_0\":\"media/foreign.png\"}}}}}";
        server.expect(anything())
                .andRespond(withSuccess(response(answer), MediaType.APPLICATION_JSON));
        assertThat(service.generate(question()).content().getVariables().getImage())
                .containsEntry("img_0", "media/foreign.png");
    }

    @Test
    @DisplayName(
            "trả về BadRequestException AI chưa trả lời đầy đủ và vẫn ghi usage khi finish_reason là length")
    void test_generate_009() throws Exception {
        String truncated =
                mapper.writeValueAsString(
                        Map.of(
                                "choices",
                                java.util.List.of(
                                        Map.of(
                                                "finish_reason",
                                                "length",
                                                "message",
                                                Map.of("content", "{\"answer\":"))),
                                "usage",
                                Map.of(
                                        "prompt_tokens",
                                        10,
                                        "completion_tokens",
                                        20,
                                        "total_tokens",
                                        30)));
        server.expect(anything()).andRespond(withSuccess(truncated, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> service.generate(question()))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("AI chưa trả lời đầy đủ");
        verify(usage).complete(any(), notNull());
    }
}
