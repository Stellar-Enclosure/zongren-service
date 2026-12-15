package top.egon.cola.tianshi.zongren.facade.dto;

import java.util.Set;

public record AdminActorPrincipal(
        Long tenantId,
        Long userId,
        String username,
        boolean superAdmin,
        boolean serviceToken,
        String clientId,
        Set<String> scopes
) {
    public long resolvedTenantId() {
        return tenantId != null && tenantId > 0L ? tenantId : 1L;
    }
}
