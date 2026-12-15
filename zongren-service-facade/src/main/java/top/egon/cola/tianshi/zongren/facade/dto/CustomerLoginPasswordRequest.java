package top.egon.cola.tianshi.zongren.facade.dto;

public record CustomerLoginPasswordRequest(
        String email,
        String password,
        String appCode,
        String channel,
        String deviceId,
        String deviceName,
        Long tenantId
) {
}
