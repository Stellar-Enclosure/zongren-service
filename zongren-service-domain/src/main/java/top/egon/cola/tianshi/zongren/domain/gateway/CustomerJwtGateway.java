package top.egon.cola.tianshi.zongren.domain.gateway;

import top.egon.cola.tianshi.zongren.domain.model.Customer;
import top.egon.cola.tianshi.zongren.domain.model.IssuedTokenPair;
import top.egon.cola.tianshi.zongren.domain.model.VerifiedCustomerToken;

import java.time.Instant;
import java.util.Map;

public interface CustomerJwtGateway {
    IssuedTokenPair issueTokenPair(
            Customer customer,
            String appCode,
            String channel,
            String deviceId,
            String sessionId,
            int accessTtlSec,
            int refreshTtlSec,
            Instant now
    );

    VerifiedCustomerToken verifyAccessToken(String rawToken, Instant now);

    VerifiedCustomerToken verifyRefreshToken(String rawToken, Instant now);

    boolean isCustomerJwt(String rawToken);

    String getIssuer();

    Map<String, Object> getPublicJwks();

    Map<String, Object> getOpenIdConfiguration(String publicBaseUrl);
}
