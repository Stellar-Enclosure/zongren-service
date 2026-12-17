package top.egon.cola.tianshi.zongren.facade.dto;

public record CustomerLoginPasswordRequest(
        String identifier,
        String email,
        String phone,
        String password,
        String appCode,
        String channel,
        String deviceId,
        String deviceName,
        Long tenantId
) {
    public CustomerLoginPasswordRequest(
            String email,
            String password,
            String appCode,
            String channel,
            String deviceId,
            String deviceName,
            Long tenantId
    ) {
        this(null, email, null, password, appCode, channel, deviceId, deviceName, tenantId);
    }
}
