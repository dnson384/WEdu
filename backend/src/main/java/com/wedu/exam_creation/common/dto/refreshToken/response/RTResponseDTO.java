package com.wedu.exam_creation.common.dto.refreshToken.response;

import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RTResponseDTO {
    private String id;
    private String jti;
    private String userId;
    private Instant expiresAt;
    private Instant issuedAt;
}
