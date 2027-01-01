package com.wedu.exam_creation.ai.usecase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClientResponseException;

final class AiAgentErrorBodyFormatter {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final int MAX_LOGGED_MISSING_REASONS = 5;
    private static final int MAX_LOGGED_REASON_LENGTH = 200;

    private AiAgentErrorBodyFormatter() {}

    static String describe(RestClientResponseException failure) {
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
