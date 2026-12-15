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
public class DeviceSession {
    private Long id;
    private String sessionId;
    private Long tenantId;
    private Long customerId;
    private String email;
    private String appCode;
    private String channel;
    private String deviceId;
    private String deviceName;
    private String platform;
    private String ipAddress;
    private Instant loginAt;
    private Instant lastActiveAt;
    private Instant expiresAt;
    private boolean revoked;
    private String revokedReason;
    private Instant revokedAt;
}
