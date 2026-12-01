package com.wedu.exam_creation.practice.controller;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.wedu.exam_creation.common.dto.exam.response.*;
import com.wedu.exam_creation.common.dto.token.ATPayload;
import com.wedu.exam_creation.common.dto.user.response.CommonUserResponseAllDTO;
import com.wedu.exam_creation.common.exception.*;
import com.wedu.exam_creation.config.SecurityConfig;
import com.wedu.exam_creation.exam.dto.response.*;
import com.wedu.exam_creation.exam.usecase.*;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.*;
import com.wedu.exam_creation.practice.usecase.*;
import com.wedu.exam_creation.security.infrastructure.filter.JwtAuthenticationFilter;
import com.wedu.exam_creation.security.infrastructure.handler.OAuth2AuthenticationSuccessHandler;
import com.wedu.exam_creation.security.infrastructure.principal.CustomUserDetails;
import com.wedu.exam_creation.security.infrastructure.provider.JwtTokenProvider;
import com.wedu.exam_creation.security.infrastructure.service.CustomOAuth2UserService;
import com.wedu.exam_creation.security.infrastructure.service.CustomUserDetailsService;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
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
    @DisplayName("trả về 200 hàng chờ khi moderator xem đáp án")
    void test_list_001() throws Exception {
        authenticate("ROLE_MODERATOR");
        when(review.list(0)).thenReturn(new Page<>(List.of(), 0, 0, 20));
        mvc.perform(get("/moderator/question-answers").header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    @DisplayName("trả về 403 khi teacher thử duyệt đáp án")
    void test_approve_002() throws Exception {
        authenticate("ROLE_TEACHER");
        mvc.perform(
                        post("/moderator/question-answers/a/approve")
                                .header("Authorization", "Bearer test-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"revision\":1}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(review);
    }

    @Test
    @DisplayName("trả về 204 khi moderator duyệt đáp án đúng revision")
    void test_approve_003() throws Exception {
        authenticate("ROLE_MODERATOR");
        mvc.perform(
                        post("/moderator/question-answers/a/approve")
                                .header("Authorization", "Bearer test-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"revision\":1}"))
                .andExpect(status().isNoContent());
        verify(review).approve("a", 1, "owner");
    }

    @Test
    @DisplayName("trả về 409 khi đáp án được người khác thay đổi trước khi duyệt")
    void test_approve_004() throws Exception {
        authenticate("ROLE_MODERATOR");
        doThrow(new ConflictException("Đã thay đổi")).when(review).approve("a", 1, "owner");
        mvc.perform(
                        post("/moderator/question-answers/a/approve")
                                .header("Authorization", "Bearer test-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"revision\":1}"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("trả về 204 khi moderator đánh dấu đáp án cần xử lý")
    void test_attention_005() throws Exception {
        authenticate("ROLE_MODERATOR");
        mvc.perform(
                        post("/moderator/question-answers/a/needs-attention")
                                .header("Authorization", "Bearer test-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"revision\":1}"))
                .andExpect(status().isNoContent());
        verify(review).needsAttention("a", 1, "owner");
    }

    @Test
    @DisplayName("trả về 204 khi moderator gửi nội dung đáp án và ảnh bằng multipart")
    void test_editWithImages_006() throws Exception {
        authenticate("ROLE_MODERATOR");
        org.springframework.mock.web.MockMultipartFile payload =
                new org.springframework.mock.web.MockMultipartFile(
                        "payload",
                        "payload.json",
                        "application/json",
                        "{\"revision\":1,\"answer\":{\"choice\":0,\"content\":{\"template\":\"<img_0>\",\"variables\":{}}}}"
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .multipart(
                                        org.springframework.http.HttpMethod.PATCH,
                                        "/moderator/question-answers/a")
                                .file(payload)
                                .file(
                                        new org.springframework.mock.web.MockMultipartFile(
                                                "content.img_0",
                                                "a.png",
                                                "image/png",
                                                new byte[] {1}))
                                .header("Authorization", "Bearer test-token"))
                .andExpect(status().isNoContent());
        verify(review).edit(eq("a"), eq(1L), any(), eq("owner"), any());
    }

    @Test
    @DisplayName("trả về 403 khi teacher gửi ảnh sửa đáp án bằng multipart")
    void test_editWithImages_007() throws Exception {
        authenticate("ROLE_TEACHER");
        mvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .multipart(
                                        org.springframework.http.HttpMethod.PATCH,
                                        "/moderator/question-answers/a")
                                .file(
                                        new org.springframework.mock.web.MockMultipartFile(
                                                "payload",
                                                "payload.json",
                                                "application/json",
                                                "{\"revision\":1,\"answer\":null}".getBytes()))
                                .header("Authorization", "Bearer test-token"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(review);
    }

    @Test
    @DisplayName("trả về 204 khi moderator vẫn gửi đáp án bằng JSON")
    void test_edit_008() throws Exception {
        authenticate("ROLE_MODERATOR");
        mvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                                        "/moderator/question-answers/a")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"revision\":1,\"answer\":{\"choice\":0,\"explanation\":\"Lời giải cũ\"}}")
                                .header("Authorization", "Bearer test-token"))
                .andExpect(status().isNoContent());
        verify(review).edit(eq("a"), eq(1L), any(), eq("owner"));
    }

    @Test
    @DisplayName("trả về 400 khi yêu cầu multipart thiếu payload")
    void test_editWithImages_009() throws Exception {
        authenticate("ROLE_MODERATOR");
        mvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .multipart(
                                        org.springframework.http.HttpMethod.PATCH,
                                        "/moderator/question-answers/a")
                                .file(
                                        new org.springframework.mock.web.MockMultipartFile(
                                                "content.img_0", new byte[] {1}))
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
