package com.wedu.exam_creation.user.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class LoginUserRequestDTOTest {
    @Test
    @DisplayName(
            "trả về 200 và email chuẩn hóa hợp lệ khi email có chữ hoa và khoảng trắng bao quanh")
    void test_setEmail_001() {
        LoginUserRequestDTO input = new LoginUserRequestDTO();
        input.setEmail("  Ab.C+Tag@GMAIL.COM  ");
        assertThat(input.getEmail()).isEqualTo("ab.c+tag@gmail.com");
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validateProperty(input, "email")).isEmpty();
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "abc gmail.com", "ab c@gmail.com", "abc@", "tên@gmail.com"})
    @DisplayName("trả về 400 và lỗi validation khi email rỗng hoặc sai định dạng sau chuẩn hóa")
    void test_setEmail_002(String email) {
        LoginUserRequestDTO input = new LoginUserRequestDTO();
        input.setEmail(email);
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validateProperty(input, "email")).isNotEmpty();
        }
    }
}
