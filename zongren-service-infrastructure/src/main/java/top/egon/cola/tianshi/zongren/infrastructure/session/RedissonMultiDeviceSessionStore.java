package top.egon.cola.tianshi.zongren.infrastructure.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RMap;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import top.egon.cola.tianshi.zongren.domain.gateway.MultiDeviceSessionStore;
import top.egon.cola.tianshi.zongren.domain.model.ActiveDeviceSlot;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Redis Hash implementation of C-end multi-device sessions:
 * Key: {@code stellar:zr:sess:{tid}:{cid}}, Field: {@code {ch}:{did}}, Value: JSON {@link ActiveDeviceSlot}.
 */
@Slf4j
public class RedissonMultiDeviceSessionStore implements MultiDeviceSessionStore {

    private static final long IN_FLIGHT_ACCESS_GRACE_SEC = 60L;
    private static final long CONCURRENT_REFRESH_GRACE_SEC = 30L;

    private static final String SAVE_LUA = """
            redis.call('HSET', KEYS[1], ARGV[1], ARGV[2])
            local ok = pcall(redis.call, 'HEXPIRE', KEYS[1], tonumber(ARGV[3]), 'FIELDS', 1, ARGV[1])
            if not ok then
                redis.call('EXPIRE', KEYS[1], tonumber(ARGV[3]))
            end
            return 1
            """;

    private static final String ROTATE_LUA = """
            local raw = redis.call('HGET', KEYS[1], ARGV[1])
            if not raw then
                return {'NOT_FOUND', ''}
            end
            local rec = cjson.decode(raw)
            local presented = ARGV[2]
            local newAtJti = ARGV[3]
            local newRtJti = ARGV[4]
            local nowSec = tonumber(ARGV[5])
            local atPrevExp = tonumber(ARGV[6])
            local rtGraceUntil = tonumber(ARGV[7])
            local newLastActive = ARGV[8]
            local newRtExp = ARGV[9]
            local ttlSec = tonumber(ARGV[10])

            if rec.refreshJti == presented then
                rec.accessJtiPrev = rec.accessJti
                rec.accessPrevExpEpochSec = atPrevExp
                rec.refreshJtiPrev = rec.refreshJti
                rec.refreshGraceUntilEpochSec = rtGraceUntil
                rec.accessJti = newAtJti
                rec.refreshJti = newRtJti
                rec.lastActiveAt = newLastActive
                rec.refreshExpiresAt = newRtExp
                local updated = cjson.encode(rec)
                redis.call('HSET', KEYS[1], ARGV[1], updated)
                local ok = pcall(redis.call, 'HEXPIRE', KEYS[1], ttlSec, 'FIELDS', 1, ARGV[1])
                if not ok then
                    redis.call('EXPIRE', KEYS[1], ttlSec)
                end
                return {'ROTATED', updated}
            end

            if rec.refreshJtiPrev ~= nil and rec.refreshJtiPrev ~= cjson.null and rec.refreshJtiPrev == presented then
                local graceUntil = tonumber(rec.refreshGraceUntilEpochSec or 0)
                if nowSec <= graceUntil then
                    return {'GRACE_HIT', raw}
                end
            end

            redis.call('HDEL', KEYS[1], ARGV[1])
            return {'REPLAY_REVOKED', ''}
            """;

    private final RedissonClient redisson;
    private final ObjectMapper objectMapper;
    private final String keyPrefix;

    public RedissonMultiDeviceSessionStore(RedissonClient redisson, ObjectMapper objectMapper, String keyPrefix) {
        this.redisson = Objects.requireNonNull(redisson, "redisson");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.keyPrefix = (keyPrefix == null || keyPrefix.isBlank()) ? "stellar:zr:sess" : keyPrefix.trim();
    }

    private String buildKey(long tenantId, long customerId) {
        return keyPrefix + ":" + tenantId + ":" + customerId;
    }

    @Override
    public void saveSlot(long tenantId, long customerId, String slotField, ActiveDeviceSlot slot, long ttlSeconds) {
        String key = buildKey(tenantId, customerId);
        long effTtl = Math.max(1L, ttlSeconds);
        try {
            String json = objectMapper.writeValueAsString(slot);
            redisson.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_WRITE,
                    SAVE_LUA,
                    RScript.ReturnType.LONG,
                    Collections.singletonList(key),
                    slotField,
                    json,
                    String.valueOf(effTtl)
            );
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to persist Zongren device slot in Redis for key=" + key, ex);
        }
    }

    @Override
    public Optional<ActiveDeviceSlot> findSlot(long tenantId, long customerId, String slotField) {
        String key = buildKey(tenantId, customerId);
        try {
            RMap<String, String> map = redisson.getMap(key, StringCodec.INSTANCE);
            String raw = map.get(slotField);
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            ActiveDeviceSlot slot = objectMapper.readValue(raw, ActiveDeviceSlot.class);
            if (isExpired(slot, Instant.now().getEpochSecond())) {
                return Optional.empty();
            }
            return Optional.of(slot);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to read Zongren device slot from Redis for key=" + key, ex);
        }
    }

    @Override
    public Map<String, ActiveDeviceSlot> listActiveSlots(long tenantId, long customerId, long nowEpochSec) {
        String key = buildKey(tenantId, customerId);
        RMap<String, String> map = redisson.getMap(key, StringCodec.INSTANCE);
        Map<String, String> rawAll = map.readAllMap();
        Map<String, ActiveDeviceSlot> result = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : rawAll.entrySet()) {
            try {
                ActiveDeviceSlot slot = objectMapper.readValue(entry.getValue(), ActiveDeviceSlot.class);
                if (!isExpired(slot, nowEpochSec)) {
                    result.put(entry.getKey(), slot);
                }
            } catch (Exception ex) {
                log.warn("Skipping malformed Zongren Redis session field={} on key={}: {}", entry.getKey(), key, ex.getMessage());
            }
        }
        return result;
    }

    @Override
    public boolean isAccessTokenActive(long tenantId, long customerId, String slotField, String accessJti, long nowEpochSec) {
        if (accessJti == null || accessJti.isBlank()) {
            return false;
        }
        Optional<ActiveDeviceSlot> opt = findSlot(tenantId, customerId, slotField);
        if (opt.isEmpty()) {
            return false;
        }
        ActiveDeviceSlot slot = opt.get();
        if (isExpired(slot, nowEpochSec)) {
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
    public RotateResult rotateSlot(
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
        String key = buildKey(tenantId, customerId);
        long effTtl = Math.max(1L, ttlSeconds);
        try {
            List<Object> res = redisson.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_WRITE,
                    ROTATE_LUA,
                    RScript.ReturnType.LIST,
                    Collections.singletonList(key),
                    slotField,
                    presentedRefreshJti,
                    newAccessJti,
                    newRefreshJti,
                    String.valueOf(nowEpochSec),
                    String.valueOf(nowEpochSec + IN_FLIGHT_ACCESS_GRACE_SEC),
                    String.valueOf(nowEpochSec + CONCURRENT_REFRESH_GRACE_SEC),
                    newLastActiveAt,
                    newRefreshExpiresAt,
                    String.valueOf(effTtl)
            );
            if (res == null || res.isEmpty()) {
                return new RotateResult(RotateStatus.NOT_FOUND, null);
            }
            RotateStatus status = RotateStatus.valueOf(String.valueOf(res.get(0)));
            String payload = res.size() > 1 && res.get(1) != null ? String.valueOf(res.get(1)) : "";
            ActiveDeviceSlot slot = payload.isBlank() ? null : objectMapper.readValue(payload, ActiveDeviceSlot.class);
            return new RotateResult(status, slot);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to rotate Zongren device slot in Redis for key=" + key, ex);
        }
    }

    @Override
    public void removeSlot(long tenantId, long customerId, String slotField) {
        String key = buildKey(tenantId, customerId);
        redisson.getMap(key, StringCodec.INSTANCE).fastRemove(slotField);
    }

    @Override
    public boolean removeBySessionId(long tenantId, long customerId, String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return false;
        }
        String key = buildKey(tenantId, customerId);
        RMap<String, String> map = redisson.getMap(key, StringCodec.INSTANCE);
        Map<String, String> all = map.readAllMap();
        boolean removed = false;
        for (Map.Entry<String, String> entry : all.entrySet()) {
            try {
                ActiveDeviceSlot slot = objectMapper.readValue(entry.getValue(), ActiveDeviceSlot.class);
                if (sessionId.equals(slot.getSessionId())) {
                    map.fastRemove(entry.getKey());
                    removed = true;
                }
            } catch (Exception ex) {
                log.warn("Failed to parse Zongren session entry while revoking sid={} on key={}: {}", sessionId, key, ex.getMessage());
            }
        }
        return removed;
    }

    @Override
    public void removeAllSlots(long tenantId, long customerId) {
        String key = buildKey(tenantId, customerId);
        redisson.getKeys().delete(key);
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
}
