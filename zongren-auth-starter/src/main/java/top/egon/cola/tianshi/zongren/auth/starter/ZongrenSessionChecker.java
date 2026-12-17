package top.egon.cola.tianshi.zongren.auth.starter;

import java.time.Instant;

@FunctionalInterface
public interface ZongrenSessionChecker {

    ZongrenSessionChecker ALWAYS_ACTIVE = (tenantId, customerId, channel, deviceId, accessJti, now) -> true;

    boolean isCustomerSessionActive(
            long tenantId,
            long customerId,
            String channel,
            String deviceId,
            String accessJti,
            Instant now
    );
}
