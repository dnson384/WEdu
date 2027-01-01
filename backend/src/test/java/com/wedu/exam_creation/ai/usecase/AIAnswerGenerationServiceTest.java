package com.wedu.exam_creation.ai.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.ai.domain.entity.AiUsageEntity;
import com.wedu.exam_creation.ai.infrastructure.AIImageService;
import com.wedu.exam_creation.ai.properties.DeepSeekProperties;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.dto.question.response.VariablesDTO;
import com.wedu.exam_creation.common.exception.BadRequestException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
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
        DeepSeekProperties properties = new DeepSeekProperties();
        properties.setModel("deepseek-flash");
        when(usage.begin(anyString())).thenReturn(new AiUsageEntity());
        service = new AIAnswerGenerationService(properties, mapper, usage, images, builder.build());
    }

    private String response(String content) throws Exception {
        return mapper.writeValueAsString(
                Map.of(
                        "choices",
                        List.of(
                                Map.of(
                                        "finish_reason",
                                        "stop",
                                        "message",
                                        Map.of("content", content)))));
    }

    private List<ContentDTO> contentsWithImages(int count) {
        List<ContentDTO> contents = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            VariablesDTO variables = new VariablesDTO();
            variables.setImage(Map.of("img_" + i + "_0", "media/img_" + i + ".png"));
            contents.add(new ContentDTO("Nội dung", variables));
        }
        return contents;
    }

    @Test
    @DisplayName("trả về 200 và JsonNode kết quả và hoàn tất usage khi AI trả JSON đúng cấu trúc")
    void test_request_001() throws Exception {
        server.expect(requestTo("https://ai.invalid/chat/completions"))
                .andRespond(
                        withSuccess(response("{\"accepted\":true}"), MediaType.APPLICATION_JSON));

        JsonNode result = service.request("Kiểm tra đáp án", "{\"payload\":1}", List.of());

        assertThat(result.path("accepted").asBoolean()).isTrue();
        verify(usage).complete(any(), any());
        server.verify();
    }

    @Test
    @DisplayName("trả về 200 và request kèm ảnh data URL và tiêu đề khi nội dung có S3 key hợp lệ")
    void test_request_002() throws Exception {
        when(images.dataUrl("media/graph.png")).thenReturn("data:image/png;base64,AAAA");
        VariablesDTO variables = new VariablesDTO();
        variables.setImage(Map.of("img_0", "media/graph.png"));
        List<ContentDTO> contents = List.of(new ContentDTO("Câu hỏi <img_0>", variables));
        server.expect(
                        content()
                                .string(
                                        Matchers.allOf(
                                                Matchers.containsString("Kiểm tra đáp án"),
                                                Matchers.containsString(
                                                        "data:image/png;base64,AAAA"),
                                                Matchers.containsString("Câu hỏi / img_0"),
                                                Matchers.containsString("\"json_object\""))))
                .andRespond(
                        withSuccess(response("{\"accepted\":true}"), MediaType.APPLICATION_JSON));

        JsonNode result = service.request("Kiểm tra đáp án", "{\"payload\":1}", contents);

        assertThat(result.path("accepted").asBoolean()).isTrue();
        verify(images).dataUrl("media/graph.png");
        server.verify();
    }

    @Test
    @DisplayName(
            "trả về 400 và BadRequestException trước khi gọi AI và không ghi usage khi số ảnh vượt mười hai")
    void test_request_003() {
        when(images.dataUrl(anyString())).thenReturn("data:image/png;base64,AAAA");
        List<ContentDTO> contents = contentsWithImages(13);

        assertThatThrownBy(() -> service.request("Kiểm tra đáp án", "{}", contents))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("quá nhiều ảnh");

        verifyNoInteractions(usage);
        server.verify();
    }

    @Test
    @DisplayName(
            "trả về 400 và BadRequestException trước khi gọi AI và không ghi usage khi tổng ảnh vượt hai mươi bốn MiB")
    void test_request_004() {
        String largeDataUrl = "data:image/png;base64," + "A".repeat(2 * 1024 * 1024);
        when(images.dataUrl(anyString())).thenReturn(largeDataUrl);
        List<ContentDTO> contents = contentsWithImages(12);

        assertThatThrownBy(() -> service.request("Kiểm tra đáp án", "{}", contents))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("vượt giới hạn");

        verifyNoInteractions(usage);
        server.verify();
    }

    @Test
    @DisplayName(
            "trả về 400 và BadRequestException và vẫn ghi usage unknown khi AI trả nội dung không phải JSON")
    void test_request_005() {
        server.expect(anything()).andRespond(withSuccess("not json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> service.request("Kiểm tra đáp án", "{}", List.of()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("không hợp lệ");

        verify(usage).complete(any(), any());
    }

    @Test
    @DisplayName(
            "trả về 400 và BadRequestException và vẫn hoàn tất usage khi AI kết thúc không trọn vẹn")
    void test_request_006() throws Exception {
        String truncated =
                mapper.writeValueAsString(
                        Map.of(
                                "choices",
                                List.of(
                                        Map.of(
                                                "finish_reason",
                                                "length",
                                                "message",
                                                Map.of("content", "{\"accepted\":true")))));
        server.expect(anything()).andRespond(withSuccess(truncated, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> service.request("Kiểm tra đáp án", "{}", List.of()))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("AI chưa trả lời đầy đủ");

        verify(usage).complete(any(), any());
    }

    @Test
    @DisplayName(
            "trả về 503 và ResourceAccessException và ghi usage unknown khi dịch vụ AI timeout")
    void test_request_007() {
        server.expect(anything()).andRespond(withException(new SocketTimeoutException("timeout")));

        assertThatThrownBy(() -> service.request("Kiểm tra đáp án", "{}", List.of()))
                .isInstanceOf(ResourceAccessException.class);

        verify(usage).complete(any(), any());
    }

    @Test
    @DisplayName(
            "trả về 400 và BadRequestException và không gọi usage khi không đọc được ảnh từ S3")
    void test_request_008() {
        when(images.dataUrl("media/bad.png")).thenThrow(new BadRequestException("Ảnh lỗi"));
        VariablesDTO variables = new VariablesDTO();
        variables.setImage(Map.of("img_0", "media/bad.png"));
        List<ContentDTO> contents = List.of(new ContentDTO("Nội dung", variables));

        assertThatThrownBy(() -> service.request("Kiểm tra đáp án", "{}", contents))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Ảnh lỗi");

        verifyNoInteractions(usage);
        server.verify();
    }
}
