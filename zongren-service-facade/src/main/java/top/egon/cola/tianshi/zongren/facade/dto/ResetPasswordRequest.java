package top.egon.cola.tianshi.zongren.facade.dto;

public record ResetPasswordRequest(
        String channel,
        String email,
        String phone,
        String otpCode,
        String newPassword,
        Boolean revokeOtherSessions,
        Long tenantId
) {
}
