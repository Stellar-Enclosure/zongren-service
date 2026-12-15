package top.egon.cola.tianshi.zongren.facade.dto;

public record SaveClientAppRequest(
        Long tenantId,
        String appCode,
        String clientId,
        String appNameZh,
        String appNameEn,
        String clientType,
        String redirectUris,
        String allowedChannels,
        Integer defaultMaxDevices,
        Integer accessTtlSec,
        Integer refreshTtlSec,
        String status
) {
}
