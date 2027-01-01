package com.wedu.exam_creation.ai.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClientResponseException;

class AiAgentErrorBodyFormatterTest {
    private RestClientResponseException failure(String contentType, String body) {
        HttpHeaders headers = new HttpHeaders();
        if (contentType != null) {
            headers.set(HttpHeaders.CONTENT_TYPE, contentType);
        }
        return new RestClientResponseException(
                "error",
                502,
                "Bad Gateway",
                headers,
                body.getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("trả về tóm tắt message và tối đa 5 reason khi body lỗi có cấu trúc")
    void test_describe_001() {
        String longReason = "a".repeat(250);
        String body =
                """
                {
                  "detail": {
                    "message": "Không thể\\n sinh đủ câu hỏi",
                    "missing": [
                      {"reason": "%s"},
                      {"reason": "reason-2"},
                      {"reason": "reason-3"},
                      {"reason": "reason-4"},
                      {"reason": "reason-5"},
                      {"reason": "reason-6"},
                      {"reason": "reason-7"}
                    ]
                  }
                }
                """
                        .formatted(longReason);

        String result = AiAgentErrorBodyFormatter.describe(failure("application/json", body));

        assertThat(result)
                .startsWith("Không thể sinh đủ câu hỏi; " + "a".repeat(200) + "...")
                .contains("reason-2")
                .contains("reason-5")
                .doesNotContain("reason-6")
                .endsWith("; ...2 item khác");
    }

    @Test
    @DisplayName("trả về detail text đã chuẩn hóa khoảng trắng khi detail là chuỗi")
    void test_describe_002() {
        String result =
                AiAgentErrorBodyFormatter.describe(
                        failure("application/json", "{\"detail\":\"  Lỗi   đoạn  \"}"));

        assertThat(result).isEqualTo("Lỗi đoạn");
    }

    @Test
    @DisplayName("trả về metadata body khi proxy trả HTML và không lộ nội dung")
    void test_describe_003() {
        String body = "<html><body>upstream proxy secret</body></html>";

        String result = AiAgentErrorBodyFormatter.describe(failure("text/html", body));

        assertThat(result)
                .startsWith("body không phải JSON contract (text/html, ")
                .contains(String.valueOf(body.length()) + " ký tự")
                .doesNotContain("upstream proxy secret");
    }

    @Test
    @DisplayName("trả về thông báo body rỗng khi response không có nội dung")
    void test_describe_004() {
        String result = AiAgentErrorBodyFormatter.describe(failure("application/json", ""));

        assertThat(result).isEqualTo("không có response body (application/json)");
    }

    @Test
    @DisplayName("trả về metadata body khi JSON detail không có message hoặc reason")
    void test_describe_005() {
        String body = "{\"detail\":{\"other\":true}}";

        String result = AiAgentErrorBodyFormatter.describe(failure("application/json", body));

        assertThat(result)
                .startsWith("body không phải JSON contract (application/json, ")
                .contains(String.valueOf(body.length()) + " ký tự");
    }
}
