package top.egon.cola.tianshi.zongren.auth.starter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RMap;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

@Slf4j
public class RedissonZongrenSessionChecker implements ZongrenSessionChecker, AutoCloseable {

    public static final String DEFAULT_KEY_PREFIX = "stellar:zr:sess";

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final String normalizedPrefix;
    private final boolean ownsClient;

    public RedissonZongrenSessionChecker(RedissonClient redissonClient, ObjectMapper objectMapper) {
        this(redissonClient, objectMapper, DEFAULT_KEY_PREFIX, false);
    }

    public RedissonZongrenSessionChecker(
            RedissonClient redissonClient,
            ObjectMapper objectMapper,
            String keyPrefix,
            boolean ownsClient
    ) {
        this.redissonClient = Objects.requireNonNull(redissonClient, "redissonClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        String prefix = (keyPrefix == null || keyPrefix.isBlank()) ? DEFAULT_KEY_PREFIX : keyPrefix.trim();
        this.normalizedPrefix = prefix.endsWith(":") ? prefix : prefix + ":";
        this.ownsClient = ownsClient;
    }

    @Override
    public boolean isCustomerSessionActive(
            long tenantId,
            long customerId,
            String channel,
            String deviceId,
            String accessJti,
            Instant now
    ) {
        if (accessJti == null || accessJti.isBlank()
                || channel == null || channel.isBlank()
                || deviceId == null || deviceId.isBlank()) {
            return false;
        }
        String key = normalizedPrefix + tenantId + ":" + customerId;
        String chTrimmed = channel.trim();
        String didTrimmed = deviceId.trim();
        RMap<String, String> map = redissonClient.getMap(key, StringCodec.INSTANCE);

        String raw = map.get(chTrimmed + ":" + didTrimmed);
        if (raw == null || raw.isBlank()) {
            String lowerField = chTrimmed.toLowerCase(Locale.ROOT) + ":" + didTrimmed;
            if (!lowerField.equals(chTrimmed + ":" + didTrimmed)) {
                raw = map.get(lowerField);
            }
        }
        if (raw == null || raw.isBlank()) {
            String upperField = chTrimmed.toUpperCase(Locale.ROOT) + ":" + didTrimmed;
            if (!upperField.equals(chTrimmed + ":" + didTrimmed)) {
                raw = map.get(upperField);
            }
        }
        return evaluateSlotPayload(raw, accessJti, now, key);
    }

    boolean evaluateSlotPayload(String raw, String accessJti, Instant now, String key) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        String trimmedRaw = raw.trim();
        if (!trimmedRaw.startsWith("{")) {
            return accessJti.equals(trimmedRaw);
        }
        try {
            JsonNode node = objectMapper.readTree(trimmedRaw);
            if (node.path("revoked").asBoolean(false)) {
                return false;
            }
            String expText = firstNonBlank(node, "rtExp", "refreshExpiresAt", "expiresAt");
            if (expText != null) {
                try {
                    if (!Instant.parse(expText).isAfter(now)) {
                        return false;
                    }
                } catch (Exception ignored) {
                    // ignore non-ISO expiry representation if active jti matches
                }
            }
            String activeJti = firstNonBlank(node, "accessJti", "atJti", "jti");
            if (accessJti.equals(activeJti)) {
                return true;
            }
            String prevJti = firstNonBlank(node, "accessJtiPrev", "prevAccessJti", "atJtiPrev");
            if (prevJti != null && accessJti.equals(prevJti)) {
                long graceEpoch = firstPositiveLong(node, "accessPrevExpEpochSec", "atPrevExpEpochSec", "prevAccessExpEpochSec");
                return graceEpoch == 0L || now.getEpochSecond() <= graceEpoch;
            }
            return false;
        } catch (Exception ex) {
            log.warn("Failed to parse Zongren Redis session payload for key={}: {}", key, ex.getMessage());
            return false;
        }
    }

    private static String firstNonBlank(JsonNode node, String... fields) {
        for (String field : fields) {
            JsonNode child = node.get(field);
            if (child != null && !child.isNull()) {
                String text = child.asText("").trim();
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        return null;
    }

    private static long firstPositiveLong(JsonNode node, String... fields) {
        for (String field : fields) {
            JsonNode child = node.get(field);
            if (child != null && child.isNumber()) {
                long v = child.asLong(0L);
                if (v > 0L) {
                    return v;
                }
            }
        }
        return 0L;
    }

    @Override
    public void close() {
        if (ownsClient) {
            redissonClient.shutdown();
        }
    }
}
