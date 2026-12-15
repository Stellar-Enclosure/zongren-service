package top.egon.cola.tianshi.zongren.facade.dto;

import java.time.Instant;

public record AdminSessionView(
        String sessionId,
        Long tenantId,
        Long customerId,
        String email,
        String appCode,
        String channel,
        String deviceId,
        String deviceName,
        String platform,
        String ipAddress,
        boolean online,
        Instant loginAt,
        Instant lastActiveAt,
        Instant expiresAt,
        boolean revoked,
        String revokedReason,
        Instant revokedAt
) {
}
