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
public class Customer {
    private Long id;
    private Long tenantId;
    private String customerNo;
    private String email;
    private String phoneE164;
    private boolean phoneVerified;
    private String passwordHash;
    private String nickname;
    private String avatarUrl;
    private String locale;
    private boolean eduVerified;
    private String eduDomain;
    private String registerAppCode;
    private String registerSource;
    private String status;
    private Instant lastLoginAt;
    private Instant createdAt;
    private Instant updatedAt;

    public boolean isActive() {
        return "ACTIVE".equalsIgnoreCase(status);
    }

    public boolean hasPassword() {
        return passwordHash != null && !passwordHash.isBlank();
    }
}
