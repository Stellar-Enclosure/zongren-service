package top.egon.cola.tianshi.zongren.facade.dto;

public record CustomerLoginOtpRequest(
        String email,
        String otpCode,
        String appCode,
        String channel,
        String deviceId,
        String deviceName,
        String nickname,
        Long tenantId
) {
}
