package top.egon.cola.tianshi.zongren.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OAuthAuthorizationCode {
    private String code;
    private Long tenantId;
    private Long customerId;
    private String clientId;
    private String appCode;
    private String redirectUri;
    private String codeChallenge;
    private String codeChallengeMethod;
    private String scope;
    private String channel;
    private String deviceId;
    private String deviceName;
    private Instant expiresAt;
    private boolean consumed;
    private Instant createdAt;
}
