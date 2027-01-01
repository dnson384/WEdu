package com.wedu.exam_creation.ai.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wedu.exam_creation.ai.dto.AiAgentGenerationResultDTO;
import com.wedu.exam_creation.ai.properties.AiAgentProperties;
import com.wedu.exam_creation.common.dto.ai.request.GenerateQuestionRequestDTO;
import com.wedu.exam_creation.common.exception.AIGenerationException;
import java.net.SocketTimeoutException;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AiAgentQuestionGenerationAdapterTest {
    private final AiAgentProperties properties = new AiAgentProperties();
    private final RestClient.Builder builder =
            RestClient.builder().baseUrl("https://agent.invalid");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final Logger logger =
            (Logger) LoggerFactory.getLogger(AiAgentQuestionGenerationAdapter.class);
    private ListAppender<ILoggingEvent> logs;
    private AiAgentQuestionGenerationAdapter adapter;

    @BeforeEach
    void setup() {
        properties.setBaseUrl("https://agent.invalid");
        properties.setInternalApiKey("secret-key");
        properties.setTimeoutSeconds(300);
        adapter = new AiAgentQuestionGenerationAdapter(properties, builder.build());
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void cleanup() {
        logger.detachAppender(logs);
        logs.stop();
    }

    private List<GenerateQuestionRequestDTO> requests() {
        return List.of(
                new GenerateQuestionRequestDTO(
                        2,
                        "chapter-1",
                        "Chương 1",
                        "lesson-1",
                        "Bài 1",
                        "Bài tập",
                        "Nhiều lựa chọn",
                        "Nhận biết",
                        "outcome-1",
                        List.of()));
    }

    private String loggedMessages() {
        return logs.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .reduce("", (left, right) -> left + right);
    }

    @Test
    @DisplayName("trả về 200 và danh sách câu hỏi và usage khi agent trả 200 hợp lệ")
    void test_generateQuestions_001() {
        server.expect(requestTo("https://agent.invalid/ai/generate-missing-question"))
                .andExpect(
                        header(
                                AiAgentQuestionGenerationAdapter.INTERNAL_API_KEY_HEADER,
                                "secret-key"))
                .andExpect(jsonPath("$.requests[0].numberOfQuestions").value(2))
                .andExpect(jsonPath("$.requests[0].chapterId").value("chapter-1"))
                .andExpect(jsonPath("$.requests[0].lessonId").value("lesson-1"))
                .andRespond(
                        withSuccess(
                                """
                                {
                                  "questions": [
                                    {
                                      "chapterId": "chapter-1",
                                      "lessonId": "lesson-1",
                                      "exerciseType": "Bài tập",
                                      "difficultyLevel": "Nhận biết",
                                      "learningOutcome": "outcome-1",
                                      "questionType": "Nhiều lựa chọn",
                                      "question": {
                                        "template": "Câu hỏi <math_0>",
                                        "variables": {"math": {"math_0": "x"}, "image": {}}
                                      },
                                      "options": []
                                    }
                                  ],
                                  "usage": {
                                    "model": "deepseek-chat",
                                    "promptTokens": 10,
                                    "completionTokens": 20,
                                    "totalTokens": 30,
                                    "cacheHitTokens": 1,
                                    "llmCalls": 2
                                  }
                                }
                                """,
                                MediaType.APPLICATION_JSON));

        AiAgentGenerationResultDTO result = adapter.generateQuestions(requests());

        assertThat(result.getQuestions()).hasSize(1);
        assertThat(result.getQuestions().get(0).getChapterId()).isEqualTo("chapter-1");
        assertThat(result.getQuestions().get(0).getQuestion().getTemplate())
                .isEqualTo("Câu hỏi <math_0>");
        assertThat(result.getUsage().getTotalTokens()).isEqualTo(30);
        assertThat(result.getUsage().getLlmCalls()).isEqualTo(2);
        server.verify();
    }

    @Test
    @DisplayName("trả về 500 và AIGenerationException khi agent báo lỗi 502")
    void test_generateQuestions_002() {
        server.expect(requestTo("https://agent.invalid/ai/generate-missing-question"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> adapter.generateQuestions(requests()))
                .isInstanceOf(AIGenerationException.class)
                .hasMessage("Không thể gọi dịch vụ sinh câu hỏi");
        server.verify();
    }

    @Test
    @DisplayName("trả về 500 và AIGenerationException trước khi gọi HTTP khi thiếu cấu hình")
    void test_generateQuestions_003() {
        properties.setInternalApiKey("");

        assertThatThrownBy(() -> adapter.generateQuestions(requests()))
                .isInstanceOf(AIGenerationException.class)
                .hasMessage("Chưa cấu hình dịch vụ AI Agent");
        server.verify();
    }

    @Test
    @DisplayName("trả về 200 và kết quả rỗng và không gọi HTTP khi danh sách yêu cầu rỗng")
    void test_generateQuestions_004() {
        AiAgentGenerationResultDTO result = adapter.generateQuestions(List.of());

        assertThat(result.getQuestions()).isEmpty();
        assertThat(result.getUsage()).isNull();
        server.verify();
    }

    @Test
    @DisplayName(
            "trả về 500 và ghi log an toàn message cùng missing.reason khi agent trả 502 có cấu trúc")
    void test_generateQuestions_005() {
        server.expect(requestTo("https://agent.invalid/ai/generate-missing-question"))
                .andRespond(
                        withStatus(HttpStatus.BAD_GATEWAY)
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(
                                        """
                                        {
                                          "detail": {
                                            "message": "Không thể sinh đủ câu hỏi hợp lệ sau số vòng lặp cho phép",
                                            "missing": [
                                              {
                                                "chapterId": "chapter-1",
                                                "missing": 1,
                                                "reason": "DeepSeek trả HTTP 502"
                                              },
                                              {
                                                "chapterId": "chapter-2",
                                                "missing": 1,
                                                "reason": "AI chưa dừng bình thường (finish_reason=length)"
                                              }
                                            ]
                                          }
                                        }
                                        """));

        assertThatThrownBy(() -> adapter.generateQuestions(requests()))
                .isInstanceOf(AIGenerationException.class)
                .hasMessage("Không thể gọi dịch vụ sinh câu hỏi");
        assertThat(loggedMessages())
                .contains("HTTP 502")
                .contains("Không thể sinh đủ câu hỏi hợp lệ")
                .contains("DeepSeek trả HTTP 502")
                .contains("finish_reason=length")
                .doesNotContain("secret-key")
                .doesNotContain("Câu hỏi <math_0>");
        server.verify();
    }

    @Test
    @DisplayName("trả về 500 và ghi log status nhưng không log nội dung khi proxy trả 502 HTML")
    void test_generateQuestions_006() {
        server.expect(requestTo("https://agent.invalid/ai/generate-missing-question"))
                .andRespond(
                        withStatus(HttpStatus.BAD_GATEWAY)
                                .contentType(MediaType.TEXT_HTML)
                                .body("<html><body>upstream proxy secret</body></html>"));

        assertThatThrownBy(() -> adapter.generateQuestions(requests()))
                .isInstanceOf(AIGenerationException.class)
                .hasMessage("Không thể gọi dịch vụ sinh câu hỏi");
        assertThat(loggedMessages())
                .contains("HTTP 502")
                .contains("body không phải JSON contract")
                .doesNotContain("upstream proxy secret")
                .doesNotContain("secret-key");
        server.verify();
    }

    @Test
    @DisplayName("trả về 500 và AIGenerationException khi agent trả JSON thiếu questions")
    void test_generateQuestions_007() {
        server.expect(requestTo("https://agent.invalid/ai/generate-missing-question"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> adapter.generateQuestions(requests()))
                .isInstanceOf(AIGenerationException.class)
                .hasMessage("AI Agent trả dữ liệu không hợp lệ");
        server.verify();
    }

    @Test
    @DisplayName("trả về 500 và ghi log timeout an toàn khi kết nối agent bị timeout")
    void test_generateQuestions_008() {
        server.expect(requestTo("https://agent.invalid/ai/generate-missing-question"))
                .andRespond(withException(new SocketTimeoutException("timed out")));

        assertThatThrownBy(() -> adapter.generateQuestions(requests()))
                .isInstanceOf(AIGenerationException.class)
                .hasMessage("Không thể gọi dịch vụ sinh câu hỏi");
        assertThat(loggedMessages())
                .contains("lỗi kết nối/timeout")
                .doesNotContain("secret-key")
                .doesNotContain("timed out");
        server.verify();
    }
}
