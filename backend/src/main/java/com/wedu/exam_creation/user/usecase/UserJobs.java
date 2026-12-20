package com.wedu.exam_creation.user.usecase;

import com.wedu.exam_creation.user.domain.repository.IUserRepository;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
public class UserJobs {
    private static final Logger LOG = LoggerFactory.getLogger(UserJobs.class);
    private final IUserRepository users;
    private final Clock clock;

    public UserJobs(IUserRepository users, Clock clock) {
        this.users = users;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60_000)
    public void expirePlusAccounts() {
        try {
            users.expirePlusAccounts(clock.instant());
        } catch (RuntimeException exception) {
            LOG.warn("PLUS expiration will be retried: {}", exception.getClass().getSimpleName());
        }
    }
}
