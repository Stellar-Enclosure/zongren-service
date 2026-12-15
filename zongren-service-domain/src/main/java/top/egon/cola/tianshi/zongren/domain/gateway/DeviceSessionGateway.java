package top.egon.cola.tianshi.zongren.domain.gateway;

import top.egon.cola.tianshi.zongren.domain.model.DeviceSession;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DeviceSessionGateway {
    void create(DeviceSession session);

    Optional<DeviceSession> findBySessionId(String sessionId);

    List<DeviceSession> listByCustomer(long tenantId, long customerId);

    List<DeviceSession> queryAdminSessions(long tenantId, String email, String appCode, boolean activeOnly, Instant now);

    void touchSession(String sessionId, Instant lastActiveAt, Instant expiresAt);

    void revokeBySessionId(String sessionId, String reason, Instant revokedAt);

    void revokeActiveByCustomerAndSlot(long tenantId, long customerId, String channel, String deviceId, String excludeSessionId, String reason, Instant revokedAt);

    void revokeAllByCustomer(long tenantId, long customerId, String reason, Instant revokedAt);
}
