package top.egon.cola.tianshi.zongren.facade.dto;

import java.time.Instant;

public record ClientAppView(
        Long id,
        Long tenantId,
        String appCode,
        String clientId,
        String appNameZh,
        String appNameEn,
        String clientType,
        String redirectUris,
        String allowedChannels,
        int defaultMaxDevices,
        int accessTtlSec,
        int refreshTtlSec,
        String status,
        Instant createdAt,
        Instant updatedAt
) {
}
