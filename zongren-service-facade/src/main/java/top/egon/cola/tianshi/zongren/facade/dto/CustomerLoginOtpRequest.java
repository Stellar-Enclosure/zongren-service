package top.egon.cola.tianshi.zongren.facade.dto;

public record CustomerLoginOtpRequest(
        String email,
        String phone,
        String otpCode,
        String appCode,
        String channel,
        String deviceId,
        String deviceName,
        String nickname,
        Long tenantId
) {
    public CustomerLoginOtpRequest(
            String email,
            String otpCode,
            String appCode,
            String channel,
            String deviceId,
            String deviceName,
            String nickname,
            Long tenantId
    ) {
        this(email, null, otpCode, appCode, channel, deviceId, deviceName, nickname, tenantId);
    }
}
