package top.egon.cola.tianshi.zongren.facade.dto;

public record CustomerPrincipal(
        Long tenantId,
        Long customerId,
        String customerNo,
        String email,
        String phoneE164,
        String nickname,
        boolean eduVerified,
        String appCode,
        String channel,
        String deviceId,
        String sessionId,
        String jti
) {
    public CustomerPrincipal(
            Long tenantId,
            Long customerId,
            String email,
            String phoneE164,
            String nickname,
            boolean eduVerified,
            String appCode,
            String channel,
            String deviceId,
            String sessionId,
            String jti
    ) {
        this(tenantId, customerId, "", email, phoneE164, nickname, eduVerified, appCode, channel, deviceId, sessionId, jti);
    }

    public String phone() {
        return phoneE164;
    }
}
