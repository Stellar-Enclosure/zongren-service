package top.egon.cola.tianshi.zongren.facade.dto;

public record SendOtpRequest(
        String email,
        String purpose,
        Long tenantId,
        String appCode
) {
}
