package top.egon.cola.tianshi.zongren.domain.gateway;

import top.egon.cola.tianshi.zongren.domain.model.OAuthAuthorizationCode;

import java.time.Instant;
import java.util.Optional;

public interface OAuthCodeGateway {
    void save(OAuthAuthorizationCode authCode);

    Optional<OAuthAuthorizationCode> consumeValidCode(String code, Instant now);
}
