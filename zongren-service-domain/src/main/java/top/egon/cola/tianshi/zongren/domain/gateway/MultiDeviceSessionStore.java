package top.egon.cola.tianshi.zongren.domain.gateway;

import top.egon.cola.tianshi.zongren.domain.model.ActiveDeviceSlot;

import java.util.Map;
import java.util.Optional;

public interface MultiDeviceSessionStore {

    enum RotateStatus {
        ROTATED,
        GRACE_HIT,
        NOT_FOUND,
        REPLAY_REVOKED
    }

    record RotateResult(RotateStatus status, ActiveDeviceSlot slot) {
    }

    void saveSlot(long tenantId, long customerId, String slotField, ActiveDeviceSlot slot, long ttlSeconds);

    Optional<ActiveDeviceSlot> findSlot(long tenantId, long customerId, String slotField);

    Map<String, ActiveDeviceSlot> listActiveSlots(long tenantId, long customerId, long nowEpochSec);

    boolean isAccessTokenActive(long tenantId, long customerId, String slotField, String accessJti, long nowEpochSec);

    RotateResult rotateSlot(
            long tenantId,
            long customerId,
            String slotField,
            String presentedRefreshJti,
            String newAccessJti,
            String newRefreshJti,
            String newLastActiveAt,
            String newRefreshExpiresAt,
            long nowEpochSec,
            long ttlSeconds
    );

    void removeSlot(long tenantId, long customerId, String slotField);

    boolean removeBySessionId(long tenantId, long customerId, String sessionId);

    void removeAllSlots(long tenantId, long customerId);
}
