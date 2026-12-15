package top.egon.cola.tianshi.zongren.domain.gateway;

import top.egon.cola.tianshi.zongren.domain.model.OtpChallenge;

import java.util.Optional;

public interface OtpStore {
    Optional<OtpChallenge> findActive(long tenantId, String normalizedEmail, long nowEpochSec);

    void save(long tenantId, String normalizedEmail, OtpChallenge challenge, long ttlSeconds);

    boolean verifyAndConsume(long tenantId, String normalizedEmail, String presentedCode, long nowEpochSec);

    boolean isDevEchoEnabled();

    int getOtpTtlSeconds();

    int getCooldownSeconds();
}
