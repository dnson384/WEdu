package com.wedu.exam_creation.practice.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.wedu.exam_creation.common.dto.token.ATPayload;
import com.wedu.exam_creation.common.dto.user.response.CommonUserResponseAllDTO;
import com.wedu.exam_creation.common.exception.NotFoundException;
import com.wedu.exam_creation.config.SecurityConfig;
import com.wedu.exam_creation.practice.domain.PracticeModels;
import com.wedu.exam_creation.practice.domain.PracticeProcessingException;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.AttemptDetail;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.Page;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.Prepared;
import com.wedu.exam_creation.practice.usecase.PracticeUsecase;
import com.wedu.exam_creation.security.infrastructure.filter.JwtAuthenticationFilter;
import com.wedu.exam_creation.security.infrastructure.handler.OAuth2AuthenticationSuccessHandler;
import com.wedu.exam_creation.security.infrastructure.principal.CustomUserDetails;
import com.wedu.exam_creation.security.infrastructure.provider.JwtTokenProvider;
import com.wedu.exam_creation.security.infrastructure.service.CustomOAuth2UserService;
import com.wedu.exam_creation.security.infrastructure.service.CustomUserDetailsService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(value = PracticeController.class, properties = "app.frontend.url=http://localhost:3000")
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class PracticeControllerTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private JwtTokenProvider tokens;
    @MockitoBean private CustomUserDetailsService users;
    @MockitoBean private CustomOAuth2UserService oidc;
    @MockitoBean private OAuth2AuthenticationSuccessHandler success;
    @MockitoBean private ClientRegistrationRepository clients;
    @MockitoBean private PracticeUsecase practice;

    @Test
    @DisplayName(
            "trả về 200 và đề làm bài không có đáp án, header no-store khi teacher đọc màn làm bài")
    void test_prepare_001() throws Exception {
        authenticate("ROLE_TEACHER");
        when(practice.prepare("owner", "exam"))
                .thenReturn(new Prepared("exam", "Đề", "version", List.of(), List.of()));
        mvc.perform(get("/exam/exam/practice").header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("version"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    @DisplayName("trả về 200 và kết quả bài làm có điểm 10 khi bài đã có đáp án và điểm")
    void test_submit_002() throws Exception {
        authenticate("ROLE_TEACHER");
        when(practice.submit(eq("owner"), eq("exam"), any()))
                .thenReturn(
                        new AttemptDetail(
                                "attempt",
                                "exam",
                                "Đề",
                                Instant.EPOCH,
                                List.of(),
                                List.of(),
                                "PROVISIONAL",
                                new PracticeModels.Result(
                                        "PROVISIONAL", BigDecimal.TEN, List.of(), Instant.EPOCH),
                                null));
        mvc.perform(
                        post("/exam/exam/attempts")
                                .header("Authorization", "Bearer test-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"version\":\"v\",\"idempotencyKey\":\"1234567890123456\",\"responses\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("attempt"))
                .andExpect(jsonPath("$.result.total").value(10));
    }

    @Test
    @DisplayName(
            "trả về 403 và không gọi usecase khi moderator truy cập tính năng làm bài của teacher")
    void test_prepare_003() throws Exception {
        authenticate("ROLE_MODERATOR");
        mvc.perform(get("/exam/exam/practice").header("Authorization", "Bearer test-token"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(practice);
    }

    @Test
    @DisplayName("trả về 404 và từ chối truy cập khi lượt làm không thuộc người dùng")
    void test_detail_004() throws Exception {
        authenticate("ROLE_TEACHER");
        when(practice.detail("owner", "other")).thenThrow(new NotFoundException("Không tìm thấy"));
        mvc.perform(get("/exam-attempts/other").header("Authorization", "Bearer test-token"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("trả về 400 và không gọi usecase khi payload nộp bài không phải JSON hợp lệ")
    void test_submit_005() throws Exception {
        authenticate("ROLE_TEACHER");
        mvc.perform(
                        post("/exam/exam/attempts")
                                .header("Authorization", "Bearer test-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(practice);
    }

    @Test
    @DisplayName(
            "trả về 200 và gọi retry xử lý lại đáp án, điểm khi xử lý lại đáp án và điểm hoàn tất")
    void test_retry_006() throws Exception {
        authenticate("ROLE_TEACHER");
        mvc.perform(
                        post("/exam-attempts/attempt/retry-answers")
                                .header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk());
        verify(practice).retry("owner", "attempt");
    }

    @Test
    @DisplayName("trả về 200 và danh sách lịch sử phân trang rỗng khi teacher xem lịch sử")
    void test_history_007() throws Exception {
        authenticate("ROLE_TEACHER");
        when(practice.history("owner", null, 0)).thenReturn(new Page<>(List.of(), 0, 0, 20));
        mvc.perform(get("/exam-attempts").header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    @DisplayName(
            "trả về 503 và ID bài đã lưu, mã AI_TIMEOUT khi submit không tạo được đầy đủ đáp án")
    void test_submit_008() throws Exception {
        authenticate("ROLE_TEACHER");
        when(practice.submit(eq("owner"), eq("exam"), any()))
                .thenThrow(new PracticeProcessingException("attempt", "AI_TIMEOUT", "Bài đã lưu"));
        mvc.perform(
                        post("/exam/exam/attempts")
                                .header("Authorization", "Bearer test-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"version\":\"v\",\"idempotencyKey\":\"1234567890123456\",\"responses\":[]}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.attemptId").value("attempt"))
                .andExpect(jsonPath("$.code").value("AI_TIMEOUT"));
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
