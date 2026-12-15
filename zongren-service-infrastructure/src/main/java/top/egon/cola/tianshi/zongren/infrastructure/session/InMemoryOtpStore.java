package top.egon.cola.tianshi.zongren.infrastructure.session;

import top.egon.cola.tianshi.zongren.domain.gateway.OtpStore;
import top.egon.cola.tianshi.zongren.domain.model.OtpChallenge;
import top.egon.cola.tianshi.zongren.infrastructure.config.ZongrenProperties;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryOtpStore implements OtpStore {

    private final ZongrenProperties properties;
    private final ConcurrentHashMap<String, OtpChallenge> store = new ConcurrentHashMap<>();

    public InMemoryOtpStore(ZongrenProperties properties) {
        this.properties = properties;
    }

    private static String buildKey(long tenantId, String normalizedEmail) {
        return tenantId + ":" + normalizedEmail;
    }

    @Override
    public Optional<OtpChallenge> findActive(long tenantId, String normalizedEmail, long nowEpochSec) {
        String key = buildKey(tenantId, normalizedEmail);
        OtpChallenge existing = store.get(key);
        if (existing == null) {
            return Optional.empty();
        }
        if (existing.expiresAtEpochSec() <= nowEpochSec) {
            store.remove(key, existing);
            return Optional.empty();
        }
        return Optional.of(existing);
    }

    @Override
    public void save(long tenantId, String normalizedEmail, OtpChallenge challenge, long ttlSeconds) {
        store.put(buildKey(tenantId, normalizedEmail), challenge);
    }

    @Override
    public synchronized boolean verifyAndConsume(long tenantId, String normalizedEmail, String presentedCode, long nowEpochSec) {
        if (presentedCode == null || presentedCode.isBlank()) {
            return false;
        }
        String key = buildKey(tenantId, normalizedEmail);
        OtpChallenge existing = store.get(key);
        if (existing == null || existing.expiresAtEpochSec() <= nowEpochSec) {
            store.remove(key);
            return false;
        }
        boolean matched = MessageDigest.isEqual(
                existing.code().getBytes(StandardCharsets.US_ASCII),
                presentedCode.trim().getBytes(StandardCharsets.US_ASCII)
        );
        if (matched) {
            store.remove(key);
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
