package top.egon.cola.tianshi.zongren.facade.dto;

public record PublicClientMetaView(
        String clientId,
        String appCode,
        String appNameZh,
        String appNameEn,
        String allowedChannels,
        int defaultMaxDevices
) {
}
