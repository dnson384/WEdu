package com.wedu.exam_creation.auth.infrastructure.document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@Document("AuthOtpRateLimits")
public class OtpRateLimitDocument {
    @Id private String id;
    private String email;
    private Instant resendAt;
    private Instant expiresAt;
    private List<Instant> sentAt = new ArrayList<>();
    private long revision;
}
