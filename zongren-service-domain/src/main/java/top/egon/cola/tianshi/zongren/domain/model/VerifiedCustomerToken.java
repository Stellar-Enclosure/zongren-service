package top.egon.cola.tianshi.zongren.domain.model;

import java.time.Instant;

public record VerifiedCustomerToken(
        String tokenUse,
        Long tenantId,
        Long customerId,
        String email,
        String phoneE164,
        String nickname,
        boolean eduVerified,
        String appCode,
        String channel,
        String deviceId,
        String sessionId,
        String jti,
        Instant expiresAt
) {
}
