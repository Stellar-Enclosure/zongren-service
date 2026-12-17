package top.egon.cola.tianshi.zongren.facade.dto;

public record TokenIntrospectView(
        boolean active,
        String reason,
        String sub,
        String subType,
        String tokenUse,
        Long tenantId,
        Long customerId,
        String email,
        String phone,
        String nickname,
        boolean eduVerified,
        String eduDomain,
        String status,
        String appCode,
        String channel,
        String deviceId,
        String sessionId,
        String jti,
        Long exp
) {
    public static TokenIntrospectView inactive(String reason) {
        return new TokenIntrospectView(
                false,
                reason,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }
}
