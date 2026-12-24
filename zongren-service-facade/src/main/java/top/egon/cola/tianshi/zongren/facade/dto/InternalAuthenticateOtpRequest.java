package top.egon.cola.tianshi.zongren.facade.dto;

public record InternalAuthenticateOtpRequest(
        Long tenantId,
        String channel,
        String email,
        String phone,
        String appCode,
        String locale,
        String nickname
) {
}
