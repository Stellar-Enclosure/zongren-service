package top.egon.cola.tianshi.zongren.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CustomerIdentity {
    private Long id;
    private Long tenantId;
    private Long customerId;
    private String identityType;
    private String identifier;
    private boolean verified;
    private Instant verifiedAt;
    private Instant createdAt;
}
