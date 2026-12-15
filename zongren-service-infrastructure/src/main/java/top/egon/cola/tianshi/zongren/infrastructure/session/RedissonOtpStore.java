package top.egon.cola.tianshi.zongren.infrastructure.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import top.egon.cola.tianshi.zongren.domain.gateway.OtpStore;
import top.egon.cola.tianshi.zongren.domain.model.OtpChallenge;
import top.egon.cola.tianshi.zongren.infrastructure.config.ZongrenProperties;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Redis implementation of Email OTP store: {@code stellar:zr:otp:{tid}:{email}}.
 */
public class RedissonOtpStore implements OtpStore {

    private final RedissonClient redisson;
    private final ObjectMapper objectMapper;
    private final ZongrenProperties properties;
    private final String keyPrefix;

    public RedissonOtpStore(
            RedissonClient redisson,
            ObjectMapper objectMapper,
            ZongrenProperties properties
    ) {
        this.redisson = Objects.requireNonNull(redisson, "redisson");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.properties = Objects.requireNonNull(properties, "properties");
        String prefix = properties.getRedis().getOtpKeyPrefix();
        this.keyPrefix = (prefix == null || prefix.isBlank()) ? "stellar:zr:otp" : prefix.trim();
    }

    private String buildKey(long tenantId, String normalizedEmail) {
        return keyPrefix + ":" + tenantId + ":" + normalizedEmail;
    }

    @Override
    public Optional<OtpChallenge> findActive(long tenantId, String normalizedEmail, long nowEpochSec) {
        String key = buildKey(tenantId, normalizedEmail);
        try {
            RBucket<String> bucket = redisson.getBucket(key, StringCodec.INSTANCE);
            String raw = bucket.get();
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            OtpChallenge challenge = objectMapper.readValue(raw, OtpChallenge.class);
            if (challenge.expiresAtEpochSec() <= nowEpochSec) {
                bucket.delete();
                return Optional.empty();
            }
            return Optional.of(challenge);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to read Zongren OTP from Redis for key=" + key, ex);
        }
    }

    @Override
    public void save(long tenantId, String normalizedEmail, OtpChallenge challenge, long ttlSeconds) {
        String key = buildKey(tenantId, normalizedEmail);
        try {
            String json = objectMapper.writeValueAsString(challenge);
            redisson.getBucket(key, StringCodec.INSTANCE)
                    .set(json, Duration.ofSeconds(Math.max(1L, ttlSeconds)));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to save Zongren OTP in Redis for key=" + key, ex);
        }
    }

    @Override
    public boolean verifyAndConsume(long tenantId, String normalizedEmail, String presentedCode, long nowEpochSec) {
        if (presentedCode == null || presentedCode.isBlank()) {
            return false;
        }
        Optional<OtpChallenge> active = findActive(tenantId, normalizedEmail, nowEpochSec);
        if (active.isEmpty()) {
            return false;
        }
        boolean matched = MessageDigest.isEqual(
                active.get().code().getBytes(StandardCharsets.US_ASCII),
                presentedCode.trim().getBytes(StandardCharsets.US_ASCII)
        );
        if (matched) {
            redisson.getBucket(buildKey(tenantId, normalizedEmail), StringCodec.INSTANCE).delete();
        }
        return matched;
    }

    @Override
    public boolean isDevEchoEnabled() {
        return properties.getOtp().isDevEcho();
    }

    @Override
    public int getOtpTtlSeconds() {
        return Math.max(30, properties.getOtp().getTtlSec());
    }

    @Override
    public int getCooldownSeconds() {
        return Math.max(0, properties.getOtp().getCooldownSec());
    }
}
