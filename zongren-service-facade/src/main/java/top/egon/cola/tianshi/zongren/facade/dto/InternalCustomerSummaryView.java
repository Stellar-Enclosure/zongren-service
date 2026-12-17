package top.egon.cola.tianshi.zongren.facade.dto;

import java.time.Instant;

public record InternalCustomerSummaryView(
        Long id,
        Long tenantId,
        String customerNo,
        String email,
        String phoneE164,
        boolean phoneVerified,
        String nickname,
        boolean eduVerified,
        String eduDomain,
        String status,
        String registerAppCode,
        Instant createdAt
) {
}
