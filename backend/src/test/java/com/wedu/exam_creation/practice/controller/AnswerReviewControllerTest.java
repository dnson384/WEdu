package com.wedu.exam_creation.practice.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.wedu.exam_creation.common.dto.token.ATPayload;
import com.wedu.exam_creation.common.dto.user.response.CommonUserResponseAllDTO;
import com.wedu.exam_creation.common.exception.ConflictException;
import com.wedu.exam_creation.config.SecurityConfig;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.Page;
import com.wedu.exam_creation.practice.usecase.AnswerReviewUsecase;
import com.wedu.exam_creation.security.infrastructure.filter.JwtAuthenticationFilter;
import com.wedu.exam_creation.security.infrastructure.handler.OAuth2AuthenticationSuccessHandler;
import com.wedu.exam_creation.security.infrastructure.principal.CustomUserDetails;
import com.wedu.exam_creation.security.infrastructure.provider.JwtTokenProvider;
import com.wedu.exam_creation.security.infrastructure.service.CustomOAuth2UserService;
import com.wedu.exam_creation.security.infrastructure.service.CustomUserDetailsService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(
        value = AnswerReviewController.class,
        properties = "app.frontend.url=http://localhost:3000")
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class AnswerReviewControllerTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private JwtTokenProvider tokens;
    @MockitoBean private CustomUserDetailsService users;
    @MockitoBean private CustomOAuth2UserService oidc;
    @MockitoBean private OAuth2AuthenticationSuccessHandler success;
    @MockitoBean private ClientRegistrationRepository clients;
    @MockitoBean private AnswerReviewUsecase review;

    @Test
    @DisplayName("trả về 200 và danh sách hàng chờ rỗng khi moderator xem đáp án")
    void test_list_001() throws Exception {
        authenticate("ROLE_MODERATOR");
        when(review.list(0)).thenReturn(new Page<>(List.of(), 0, 0, 20));
        mvc.perform(get("/moderator/question-answers").header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    @DisplayName("trả về 403 và không gọi usecase khi teacher thử duyệt đáp án")
    void test_approve_002() throws Exception {
        authenticate("ROLE_TEACHER");
        mvc.perform(
                        post("/moderator/question-answers/a/approve")
                                .header("Authorization", "Bearer test-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"updatedAt\":\"1970-01-01T00:00:00Z\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(review);
    }

    @Test
    @DisplayName("trả về 204 và duyệt đáp án theo đúng updatedAt khi moderator gửi yêu cầu duyệt")
    void test_approve_003() throws Exception {
        authenticate("ROLE_MODERATOR");
        mvc.perform(
                        post("/moderator/question-answers/a/approve")
                                .header("Authorization", "Bearer test-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"updatedAt\":\"1970-01-01T00:00:00Z\"}"))
                .andExpect(status().isNoContent());
        verify(review).approve("a", Instant.EPOCH, "owner");
    }

    @Test
    @DisplayName(
            "trả về 409 và báo lỗi xung đột khi đáp án được người khác thay đổi trước khi duyệt")
    void test_approve_004() throws Exception {
        authenticate("ROLE_MODERATOR");
        doThrow(new ConflictException("Đã thay đổi"))
                .when(review)
                .approve("a", Instant.EPOCH, "owner");
        mvc.perform(
                        post("/moderator/question-answers/a/approve")
                                .header("Authorization", "Bearer test-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"updatedAt\":\"1970-01-01T00:00:00Z\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("trả về 204 và đánh dấu đáp án cần xử lý khi moderator gửi yêu cầu đánh dấu")
    void test_attention_005() throws Exception {
        authenticate("ROLE_MODERATOR");
        mvc.perform(
                        post("/moderator/question-answers/a/needs-attention")
                                .header("Authorization", "Bearer test-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"updatedAt\":\"1970-01-01T00:00:00Z\"}"))
                .andExpect(status().isNoContent());
        verify(review).needsAttention("a", Instant.EPOCH, "owner");
    }

    @Test
    @DisplayName("trả về 204 và lưu nội dung đáp án lẫn ảnh khi moderator gửi bằng multipart")
    void test_editWithImages_006() throws Exception {
        authenticate("ROLE_MODERATOR");
        MockMultipartFile payload =
                new MockMultipartFile(
                        "payload",
                        "payload.json",
                        "application/json",
                        "{\"updatedAt\":\"1970-01-01T00:00:00Z\",\"answer\":{\"choice\":0,\"content\":{\"template\":\"<img_0>\",\"variables\":{}}}}"
                                .getBytes(StandardCharsets.UTF_8));
        mvc.perform(
                        multipart(HttpMethod.PATCH, "/moderator/question-answers/a")
                                .file(payload)
                                .file(
                                        new MockMultipartFile(
                                                "content.img_0",
                                                "a.png",
                                                "image/png",
                                                new byte[] {1}))
                                .header("Authorization", "Bearer test-token"))
                .andExpect(status().isNoContent());
        verify(review).edit(eq("a"), eq(Instant.EPOCH), any(), eq("owner"), any());
    }

    @Test
    @DisplayName("trả về 403 và không gọi usecase khi teacher gửi ảnh sửa đáp án bằng multipart")
    void test_editWithImages_007() throws Exception {
        authenticate("ROLE_TEACHER");
        mvc.perform(
                        multipart(HttpMethod.PATCH, "/moderator/question-answers/a")
                                .file(
                                        new MockMultipartFile(
                                                "payload",
                                                "payload.json",
                                                "application/json",
                                                "{\"updatedAt\":\"1970-01-01T00:00:00Z\",\"answer\":null}"
                                                        .getBytes()))
                                .header("Authorization", "Bearer test-token"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(review);
    }

    @Test
    @DisplayName("trả về 204 và cập nhật đáp án khi moderator gửi đáp án bằng JSON")
    void test_edit_008() throws Exception {
        authenticate("ROLE_MODERATOR");
        mvc.perform(
                        patch("/moderator/question-answers/a")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"updatedAt\":\"1970-01-01T00:00:00Z\",\"answer\":{\"choice\":0,\"explanation\":\"Lời giải cũ\"}}")
                                .header("Authorization", "Bearer test-token"))
                .andExpect(status().isNoContent());
        verify(review).edit(eq("a"), eq(Instant.EPOCH), any(), eq("owner"));
    }

    @Test
    @DisplayName("trả về 400 và không gọi usecase khi yêu cầu multipart thiếu payload")
    void test_editWithImages_009() throws Exception {
        authenticate("ROLE_MODERATOR");
        mvc.perform(
                        multipart(HttpMethod.PATCH, "/moderator/question-answers/a")
                                .file(new MockMultipartFile("content.img_0", new byte[] {1}))
                                .header("Authorization", "Bearer test-token"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(review);
    }

    private void authenticate(String role) {
        CommonUserResponseAllDTO account = new CommonUserResponseAllDTO();
        account.setId("owner");
        account.setEmail("teacher@example.com");
        account.setRole(role);
        account.setIsActive(true);
        account.setAccountType("PLUS");
        when(tokens.getPayloadFromAccessToken("test-token"))
                .thenReturn(new ATPayload("session", "owner", "teacher@example.com", role));
        when(users.loadUserByUsername("teacher@example.com"))
                .thenReturn(new CustomUserDetails(account));
    }
}
