package com.wedu.exam_creation.ai.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wedu.exam_creation.ai.dto.AiAgentAnswerGenerationResultDTO;
import com.wedu.exam_creation.ai.dto.AiAgentAnswerRequestDTO;
import com.wedu.exam_creation.ai.properties.AiAgentProperties;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.dto.question.response.VariablesDTO;
import com.wedu.exam_creation.common.exception.AIGenerationException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AiAgentAnswerGenerationAdapterTest {
    private final AiAgentProperties properties = new AiAgentProperties();
    private final RestClient.Builder builder =
            RestClient.builder().baseUrl("https://agent.invalid");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final Logger logger =
            (Logger) LoggerFactory.getLogger(AiAgentAnswerGenerationAdapter.class);
    private ListAppender<ILoggingEvent> logs;
    private AiAgentAnswerGenerationAdapter adapter;

    @BeforeEach
    void setup() {
        properties.setBaseUrl("https://agent.invalid");
        properties.setInternalApiKey("secret-key");
        properties.setAnswerTimeoutSeconds(300);
        adapter = new AiAgentAnswerGenerationAdapter(properties, builder.build());
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void cleanup() {
        logger.detachAppender(logs);
        logs.stop();
    }

    private List<AiAgentAnswerRequestDTO> requests() {
        return List.of(
                new AiAgentAnswerRequestDTO(
                        "q1",
                        "Nhiều lựa chọn",
                        "1",
                        new ContentDTO("Câu <img_0>", new VariablesDTO()),
                        List.of(new ContentDTO("A", new VariablesDTO())),
                        Map.of("media/a.png", "data:image/png;base64,aGVsbG8=")));
    }

    @Test
    @DisplayName("trả về 200 và danh sách đáp án và usage khi agent trả 200 hợp lệ")
    void test_generateAnswers_001() {
        server.expect(requestTo("https://agent.invalid/ai/generate-answers"))
                .andExpect(
                        header(
                                AiAgentAnswerGenerationAdapter.INTERNAL_API_KEY_HEADER,
                                "secret-key"))
                .andExpect(jsonPath("$.requests[0].id").value("q1"))
                .andExpect(
                        jsonPath("$.requests[0].imageDataUrls['media/a.png']")
                                .value("data:image/png;base64,aGVsbG8="))
                .andRespond(
                        withSuccess(
                                """
                                {
                                  "answers": [
                                    {
                                      "id": "q1",
                                      "answer": {
                                        "choice": 1,
                                        "content": {
                                          "template": "Chọn <math_0>",
                                          "variables": {"math": {"math_0": "F=ma"}, "image": {}}
                                        }
                                      }
                                    }
                                  ],
                                  "usage": {
                                    "model": "deepseek-flash",
                                    "promptTokens": 10,
                                    "completionTokens": 20,
                                    "totalTokens": 30,
                                    "cacheHitTokens": 1,
                                    "llmCalls": 1
                                  }
                                }
                                """,
                                MediaType.APPLICATION_JSON));

        AiAgentAnswerGenerationResultDTO result = adapter.generateAnswers(requests());

        assertThat(result.answers()).hasSize(1);
        assertThat(result.answers().get(0).id()).isEqualTo("q1");
        assertThat(result.answers().get(0).answer().choice()).isEqualTo(1);
        assertThat(result.usage().getTotalTokens()).isEqualTo(30);
        assertThat(result.usage().getLlmCalls()).isEqualTo(1);
        assertThat(result.missing()).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("trả về 500 và AIGenerationException khi agent báo lỗi 502")
    void test_generateAnswers_002() {
        server.expect(requestTo("https://agent.invalid/ai/generate-answers"))
                .andRespond(withServerError());

        assertThatThrownBy(() -> adapter.generateAnswers(requests()))
                .isInstanceOf(AIGenerationException.class)
                .hasMessage("Không thể gọi dịch vụ tạo đáp án");
        server.verify();
    }

    @Test
    @DisplayName("trả về 500 và AIGenerationException trước khi gọi HTTP khi thiếu cấu hình")
    void test_generateAnswers_003() {
        properties.setInternalApiKey("");

        assertThatThrownBy(() -> adapter.generateAnswers(requests()))
                .isInstanceOf(AIGenerationException.class)
                .hasMessage("Chưa cấu hình dịch vụ AI Agent");
        server.verify();
    }

    @Test
    @DisplayName("trả về 200 và kết quả rỗng và không gọi HTTP khi danh sách câu hỏi rỗng")
    void test_generateAnswers_004() {
        AiAgentAnswerGenerationResultDTO result = adapter.generateAnswers(List.of());

        assertThat(result.answers()).isEmpty();
        assertThat(result.usage()).isNull();
        server.verify();
    }

    @Test
    @DisplayName(
            "trả về 500 và ghi log an toàn message cùng missing.reason khi agent trả 502 có cấu trúc")
    void test_generateAnswers_005() {
        server.expect(requestTo("https://agent.invalid/ai/generate-answers"))
                .andRespond(
                        withStatus(HttpStatus.BAD_GATEWAY)
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(
                                        """
                                        {
                                          "detail": {
                                            "message": "Không thể sinh đủ đáp án hợp lệ sau số vòng lặp cho phép",
                                            "missing": [
                                              {"id": "q1", "reason": "DeepSeek trả HTTP 502"},
                                              {"id": "q2", "reason": "AI chưa dừng bình thường (finish_reason=length)"}
                                            ]
                                          }
                                        }
                                        """));

        assertThatThrownBy(() -> adapter.generateAnswers(requests()))
                .isInstanceOf(AIGenerationException.class)
                .hasMessage("Không thể gọi dịch vụ tạo đáp án");
        String logged =
                logs.list.stream()
                        .map(ILoggingEvent::getFormattedMessage)
                        .reduce("", (left, right) -> left + right);
        assertThat(logged)
                .contains("HTTP 502")
                .contains("Không thể sinh đủ đáp án hợp lệ")
                .contains("DeepSeek trả HTTP 502")
                .contains("finish_reason=length")
                .doesNotContain("secret-key")
                .doesNotContain("data:image/png;base64");
        server.verify();
    }

    @Test
    @DisplayName("trả về 500 và ghi log status nhưng không log nội dung khi proxy trả 502 HTML")
    void test_generateAnswers_006() {
        server.expect(requestTo("https://agent.invalid/ai/generate-answers"))
                .andRespond(
                        withStatus(HttpStatus.BAD_GATEWAY)
                                .contentType(MediaType.TEXT_HTML)
                                .body("<html><body>upstream proxy secret</body></html>"));

        assertThatThrownBy(() -> adapter.generateAnswers(requests()))
                .isInstanceOf(AIGenerationException.class)
                .hasMessage("Không thể gọi dịch vụ tạo đáp án");
        String logged =
                logs.list.stream()
                        .map(ILoggingEvent::getFormattedMessage)
                        .reduce("", (left, right) -> left + right);
        assertThat(logged)
                .contains("HTTP 502")
                .contains("body không phải JSON contract")
                .doesNotContain("upstream proxy secret");
        server.verify();
    }

    @Test
    @DisplayName("trả về 200 và cả answers và missing khi agent trả 200 một phần")
    void test_generateAnswers_007() {
        server.expect(requestTo("https://agent.invalid/ai/generate-answers"))
                .andRespond(
                        withSuccess(
                                """
                                {
                                  "answers": [
                                    {
                                      "id": "q1",
                                      "answer": {
                                        "choice": 1,
                                        "content": {
                                          "template": "Chọn <math_0>",
                                          "variables": {"math": {"math_0": "F=ma"}, "image": {}}
                                        }
                                      }
                                    }
                                  ],
                                  "missing": [
                                    {"id": "q2", "reason": "Hết ngân sách wall-clock của batch"}
                                  ],
                                  "usage": {
                                    "model": "deepseek-flash",
                                    "promptTokens": 10,
                                    "completionTokens": 20,
                                    "totalTokens": 30,
                                    "cacheHitTokens": 1,
                                    "llmCalls": 1
                                  }
                                }
                                """,
                                MediaType.APPLICATION_JSON));

        AiAgentAnswerGenerationResultDTO result = adapter.generateAnswers(requests());

        assertThat(result.answers()).hasSize(1);
        assertThat(result.answers().get(0).id()).isEqualTo("q1");
        assertThat(result.missing()).hasSize(1);
        assertThat(result.missing().get(0).id()).isEqualTo("q2");
        assertThat(result.missing().get(0).reason()).contains("wall-clock");
        assertThat(result.usage().getTotalTokens()).isEqualTo(30);
        server.verify();
    }
}
