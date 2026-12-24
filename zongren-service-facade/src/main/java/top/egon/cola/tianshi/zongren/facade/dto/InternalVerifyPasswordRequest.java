package top.egon.cola.tianshi.zongren.facade.dto;

public record InternalVerifyPasswordRequest(
        Long tenantId,
        String identifier,
        String rawPassword,
        String password,
        String appCode
) {
}
