package com.wedu.exam_creation.user.usecase;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wedu.exam_creation.user.domain.repository.IUserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

class UserJobsTest {
    private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");
    private final IUserRepository users = mock(IUserRepository.class);
    private final UserJobs jobs = new UserJobs(users, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    @DisplayName(
            "trả về 200 và không có ngoại lệ khi yêu cầu chuyển tài khoản PLUS hết hạn tại thời điểm hiện hành")
    void test_expirePlusAccounts_001() {
        assertThatCode(jobs::expirePlusAccounts).doesNotThrowAnyException();

        verify(users).expirePlusAccounts(NOW);
    }

    @Test
    @DisplayName(
            "trả về 200 và không có ngoại lệ và tiếp tục thử lại ở lần chạy sau khi MongoDB tạm thời lỗi")
    void test_expirePlusAccounts_002() {
        when(users.expirePlusAccounts(NOW))
                .thenThrow(new DataAccessResourceFailureException("unavailable"))
                .thenReturn(1L);

        assertThatCode(jobs::expirePlusAccounts).doesNotThrowAnyException();
        assertThatCode(jobs::expirePlusAccounts).doesNotThrowAnyException();

        verify(users, times(2)).expirePlusAccounts(NOW);
    }
}
