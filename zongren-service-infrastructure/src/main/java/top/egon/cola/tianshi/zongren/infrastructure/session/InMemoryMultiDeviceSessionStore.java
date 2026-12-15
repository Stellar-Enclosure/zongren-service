package top.egon.cola.tianshi.zongren.infrastructure.session;

import top.egon.cola.tianshi.zongren.domain.gateway.MultiDeviceSessionStore;
import top.egon.cola.tianshi.zongren.domain.model.ActiveDeviceSlot;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryMultiDeviceSessionStore implements MultiDeviceSessionStore {

    private static final long IN_FLIGHT_ACCESS_GRACE_SEC = 60L;
    private static final long CONCURRENT_REFRESH_GRACE_SEC = 30L;

    private final ConcurrentHashMap<String, ConcurrentHashMap<String, ActiveDeviceSlot>> table = new ConcurrentHashMap<>();

    private static String buildKey(long tenantId, long customerId) {
        return tenantId + ":" + customerId;
    }

    @Override
    public void saveSlot(long tenantId, long customerId, String slotField, ActiveDeviceSlot slot, long ttlSeconds) {
        table.computeIfAbsent(buildKey(tenantId, customerId), k -> new ConcurrentHashMap<>())
                .put(slotField, copyOf(slot));
    }

    @Override
    public Optional<ActiveDeviceSlot> findSlot(long tenantId, long customerId, String slotField) {
        ConcurrentHashMap<String, ActiveDeviceSlot> map = table.get(buildKey(tenantId, customerId));
        if (map == null) {
            return Optional.empty();
        }
        ActiveDeviceSlot slot = map.get(slotField);
        if (slot == null) {
            return Optional.empty();
        }
        long nowSec = Instant.now().getEpochSecond();
        if (isExpired(slot, nowSec)) {
            map.remove(slotField, slot);
            return Optional.empty();
        }
        return Optional.of(copyOf(slot));
    }

    @Override
    public Map<String, ActiveDeviceSlot> listActiveSlots(long tenantId, long customerId, long nowEpochSec) {
        ConcurrentHashMap<String, ActiveDeviceSlot> map = table.get(buildKey(tenantId, customerId));
        if (map == null || map.isEmpty()) {
            return Map.of();
        }
        Map<String, ActiveDeviceSlot> result = new LinkedHashMap<>();
        for (Map.Entry<String, ActiveDeviceSlot> entry : map.entrySet()) {
            ActiveDeviceSlot slot = entry.getValue();
            if (isExpired(slot, nowEpochSec)) {
                map.remove(entry.getKey(), slot);
                continue;
            }
            result.put(entry.getKey(), copyOf(slot));
        }
        return result;
    }

    @Override
    public boolean isAccessTokenActive(long tenantId, long customerId, String slotField, String accessJti, long nowEpochSec) {
        if (accessJti == null || accessJti.isBlank()) {
            return false;
        }
        ConcurrentHashMap<String, ActiveDeviceSlot> map = table.get(buildKey(tenantId, customerId));
        if (map == null) {
            return false;
        }
        ActiveDeviceSlot slot = map.get(slotField);
        if (slot == null || isExpired(slot, nowEpochSec)) {
            return false;
        }
        if (accessJti.equals(slot.getAccessJti())) {
            return true;
        }
        return slot.getAccessJtiPrev() != null
                && accessJti.equals(slot.getAccessJtiPrev())
                && nowEpochSec <= slot.getAccessPrevExpEpochSec();
    }

    @Override
    public synchronized RotateResult rotateSlot(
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
    ) {
        ConcurrentHashMap<String, ActiveDeviceSlot> map = table.get(buildKey(tenantId, customerId));
        if (map == null) {
            return new RotateResult(RotateStatus.NOT_FOUND, null);
        }
        ActiveDeviceSlot slot = map.get(slotField);
        if (slot == null || isExpired(slot, nowEpochSec)) {
            if (slot != null) {
                map.remove(slotField, slot);
            }
            return new RotateResult(RotateStatus.NOT_FOUND, null);
        }

        if (presentedRefreshJti != null && presentedRefreshJti.equals(slot.getRefreshJti())) {
            ActiveDeviceSlot updated = copyOf(slot);
            updated.setAccessJtiPrev(slot.getAccessJti());
            updated.setAccessPrevExpEpochSec(nowEpochSec + IN_FLIGHT_ACCESS_GRACE_SEC);
            updated.setRefreshJtiPrev(slot.getRefreshJti());
            updated.setRefreshGraceUntilEpochSec(nowEpochSec + CONCURRENT_REFRESH_GRACE_SEC);
            updated.setAccessJti(newAccessJti);
            updated.setRefreshJti(newRefreshJti);
            updated.setLastActiveAt(newLastActiveAt);
            updated.setRefreshExpiresAt(newRefreshExpiresAt);
            map.put(slotField, updated);
            return new RotateResult(RotateStatus.ROTATED, copyOf(updated));
        }

        if (presentedRefreshJti != null
                && presentedRefreshJti.equals(slot.getRefreshJtiPrev())
                && nowEpochSec <= slot.getRefreshGraceUntilEpochSec()) {
            return new RotateResult(RotateStatus.GRACE_HIT, copyOf(slot));
        }

        map.remove(slotField);
        return new RotateResult(RotateStatus.REPLAY_REVOKED, null);
    }

    @Override
    public void removeSlot(long tenantId, long customerId, String slotField) {
        ConcurrentHashMap<String, ActiveDeviceSlot> map = table.get(buildKey(tenantId, customerId));
        if (map != null) {
            map.remove(slotField);
        }
    }

    @Override
    public boolean removeBySessionId(long tenantId, long customerId, String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return false;
        }
        ConcurrentHashMap<String, ActiveDeviceSlot> map = table.get(buildKey(tenantId, customerId));
        if (map == null) {
            return false;
        }
        boolean removed = false;
        for (Map.Entry<String, ActiveDeviceSlot> entry : map.entrySet()) {
            if (sessionId.equals(entry.getValue().getSessionId())) {
                map.remove(entry.getKey());
                removed = true;
            }
        }
        return removed;
    }

    @Override
    public void removeAllSlots(long tenantId, long customerId) {
        table.remove(buildKey(tenantId, customerId));
    }

    private static boolean isExpired(ActiveDeviceSlot slot, long nowEpochSec) {
        if (slot.getRefreshExpiresAt() == null || slot.getRefreshExpiresAt().isBlank()) {
            return false;
        }
        try {
            return Instant.parse(slot.getRefreshExpiresAt()).getEpochSecond() <= nowEpochSec;
        } catch (Exception ignored) {
            return true;
        }
    }

    private static ActiveDeviceSlot copyOf(ActiveDeviceSlot src) {
        return ActiveDeviceSlot.builder()
                .sessionId(src.getSessionId())
                .accessJti(src.getAccessJti())
                .accessJtiPrev(src.getAccessJtiPrev())
                .accessPrevExpEpochSec(src.getAccessPrevExpEpochSec())
                .refreshJti(src.getRefreshJti())
                .refreshJtiPrev(src.getRefreshJtiPrev())
                .refreshGraceUntilEpochSec(src.getRefreshGraceUntilEpochSec())
                .appCode(src.getAppCode())
                .channel(src.getChannel())
                .deviceId(src.getDeviceId())
                .deviceName(src.getDeviceName())
                .platform(src.getPlatform())
                .ip(src.getIp())
                .loginAt(src.getLoginAt())
                .lastActiveAt(src.getLastActiveAt())
                .refreshExpiresAt(src.getRefreshExpiresAt())
                .build();
    }
}
