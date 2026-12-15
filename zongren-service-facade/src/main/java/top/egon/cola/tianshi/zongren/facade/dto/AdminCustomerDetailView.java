package top.egon.cola.tianshi.zongren.facade.dto;

import java.time.Instant;
import java.util.List;

public record AdminCustomerDetailView(
        CustomerProfileView customer,
        List<CustomerIdentityView> identities,
        List<CustomerDeviceView> devices
) {
    public record CustomerIdentityView(
            Long id,
            String identityType,
            String identifier,
            boolean verified,
            Instant verifiedAt,
            Instant createdAt
    ) {
    }
}
