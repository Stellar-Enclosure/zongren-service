package top.egon.cola.tianshi.zongren.facade.dto;

public record CustomerRegisterRequest(
        String email,
        String phone,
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
    public CustomerRegisterRequest(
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
        this(email, null, otpCode, password, nickname, appCode, channel, deviceId, deviceName, tenantId, locale);
    }
}
