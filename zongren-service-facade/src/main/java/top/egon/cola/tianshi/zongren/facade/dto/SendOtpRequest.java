package top.egon.cola.tianshi.zongren.facade.dto;

public record SendOtpRequest(
        String channel,
        String email,
        String phone,
        String purpose,
        Long tenantId,
        String appCode,
        String locale
) {
    public SendOtpRequest(String email, String purpose, Long tenantId, String appCode) {
        this("EMAIL", email, null, purpose, tenantId, appCode, null);
    }
}
