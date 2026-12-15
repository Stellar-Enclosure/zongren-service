package top.egon.cola.tianshi.zongren.facade.dto;

import java.time.Instant;

public record CustomerProfileView(
        Long id,
        Long tenantId,
        String customerNo,
        String email,
        String nickname,
        String avatarUrl,
        String locale,
        boolean eduVerified,
        String eduDomain,
        boolean passwordConfigured,
        String registerAppCode,
        String registerSource,
        String status,
        Instant lastLoginAt,
        Instant createdAt
) {
}
