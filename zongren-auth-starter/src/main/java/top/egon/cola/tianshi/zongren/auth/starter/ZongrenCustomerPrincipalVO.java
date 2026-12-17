package top.egon.cola.tianshi.zongren.auth.starter;

import java.time.Instant;

public record ZongrenCustomerPrincipalVO(
        long tenantId,
        long customerId,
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
