package top.egon.cola.tianshi.zongren.facade.dto;

public record CustomerRegisterRequest(
        String email,
        String otpCode,
        String password,
        String nickname,
        String appCode,
        String channel,
        String deviceId,
        String deviceName,
        Long tenantId,
        String locale
) {
}
