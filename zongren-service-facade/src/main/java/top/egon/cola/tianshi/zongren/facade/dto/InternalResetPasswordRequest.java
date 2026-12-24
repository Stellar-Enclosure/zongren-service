package top.egon.cola.tianshi.zongren.facade.dto;

public record InternalResetPasswordRequest(
        Long tenantId,
        String channel,
        String email,
        String phone,
        String newPassword,
        String passwordHash
) {
}
