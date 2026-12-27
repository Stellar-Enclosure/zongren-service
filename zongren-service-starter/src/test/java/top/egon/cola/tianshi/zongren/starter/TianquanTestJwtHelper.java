package top.egon.cola.tianshi.zongren.starter;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import top.egon.cola.platform.tianquan.auth.starter.TianquanCustomerSessionRecordVO;
import top.egon.cola.platform.tianquan.auth.starter.TianquanJwtVerifier;
import top.egon.cola.platform.tianquan.auth.starter.TianquanSessionRecordVO;
import top.egon.cola.platform.tianquan.auth.starter.TianquanSessionStore;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@TestConfiguration(proxyBeanMethods = false)
class TianquanTestJwtHelper {

    static final String TQ_KID = "tq-test-rs256-key";
    static final String TQ_ISSUER = "https://tianquan.stellar.internal";
    static final String TQ_CUSTOMER_AUDIENCE = "stellar-toc";

    private static final KeyPair TQ_KEY_PAIR;
    private static final Set<TianquanSessionStore> REGISTERED_STORES = ConcurrentHashMap.newKeySet();

    static {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            TQ_KEY_PAIR = gen.generateKeyPair();
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @Bean
    @Primary
    TianquanJwtVerifier.JwksKeySource testTianquanJwksSource() {
        return () -> Map.of(TQ_KID, (RSAPublicKey) TQ_KEY_PAIR.getPublic());
    }

    @Bean
    SmartInitializingSingleton registerTestSessionStore(TianquanSessionStore sessionStore) {
        REGISTERED_STORES.add(sessionStore);
        return () -> REGISTERED_STORES.add(sessionStore);
    }

    static String issueStaffToken(long tenantId, long userId, String username, boolean superAdmin) {
        try {
            Instant now = Instant.now();
            Instant exp = now.plusSeconds(900);
            String jti = UUID.randomUUID().toString();
            String sid = "tq-sess-" + userId;
            String channel = "web";

            TianquanSessionRecordVO sessionRecord = new TianquanSessionRecordVO(
                    sid,
                    jti,
                    null,
                    0L,
                    "rt-" + jti,
                    null,
                    0L,
                    exp.toString(),
                    now.plusSeconds(86400).toString(),
                    now.toString(),
                    "127.0.0.1",
                    "JUnit-MockMvc",
                    "control",
                    username,
                    superAdmin,
                    userId,
                    10L
            );
            for (TianquanSessionStore store : REGISTERED_STORES) {
                store.saveSession(tenantId, userId, channel, sessionRecord, 86400L);
            }

            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .type(new JOSEObjectType("at+jwt"))
                    .keyID(TQ_KID)
                    .build();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(TQ_ISSUER)
                    .subject(String.valueOf(userId))
                    .audience(List.of("zongren"))
                    .jwtID(jti)
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(exp))
                    .claim("sub_type", "USER")
                    .claim("tid", tenantId)
                    .claim("tcode", "control")
                    .claim("sid", sid)
                    .claim("ch", channel)
                    .claim("uname", username)
                    .claim("sa", superAdmin)
                    .claim("roles", List.of("ROLE_ADMIN"))
                    .build();
            SignedJWT jwt = new SignedJWT(header, claims);
            jwt.sign(new RSASSASigner((RSAPrivateKey) TQ_KEY_PAIR.getPrivate()));
            return jwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    static String issueServiceToken(String clientId, String scope) {
        try {
            Instant now = Instant.now();
            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .type(new JOSEObjectType("at+jwt"))
                    .keyID(TQ_KID)
                    .build();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(TQ_ISSUER)
                    .subject(clientId)
                    .audience(List.of("zongren", "stellar-internal"))
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(1800)))
                    .claim("sub_type", "CLIENT")
                    .claim("client_id", clientId)
                    .claim("scope", scope)
                    .claim("tid", 1L)
                    .build();
            SignedJWT jwt = new SignedJWT(header, claims);
            jwt.sign(new RSASSASigner((RSAPrivateKey) TQ_KEY_PAIR.getPrivate()));
            return jwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    record IssuedCustomerSessionToken(String accessToken, String sessionId, String jti, List<String> evictedSessionIds) {
    }

    static IssuedCustomerSessionToken issueCustomerToken(
            TianquanSessionStore sessionStore,
            long tenantId,
            long customerId,
            String email,
            String phone,
            String nickname,
            boolean eduVerified,
            String appCode,
            String channel,
            String deviceId,
            String sessionId,
            int maxOnlineDevices
    ) {
        try {
            Instant now = Instant.now();
            Instant atExp = now.plusSeconds(1800);
            Instant rtExp = now.plusSeconds(2592000);
            String normChannel = TianquanCustomerSessionRecordVO.normalizeTocChannel(channel);
            String normDeviceId = TianquanCustomerSessionRecordVO.normalizeDeviceId(deviceId);
            String effSid = (sessionId == null || sessionId.isBlank()) ? UUID.randomUUID().toString() : sessionId;
            String effApp = (appCode == null || appCode.isBlank()) ? "smart-reader" : appCode;
            String atJti = UUID.randomUUID().toString();
            String rtJti = UUID.randomUUID().toString();

            TianquanCustomerSessionRecordVO record = new TianquanCustomerSessionRecordVO(
                    effSid,
                    normChannel,
                    normDeviceId,
                    effApp,
                    atJti,
                    null,
                    0L,
                    rtJti,
                    null,
                    0L,
                    atExp.toString(),
                    rtExp.toString(),
                    now.toString(),
                    now.getEpochSecond(),
                    "127.0.0.1",
                    "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0)",
                    email == null ? "" : email,
                    phone == null ? "" : phone,
                    nickname == null ? "" : nickname,
                    eduVerified
            );
            List<String> evicted = sessionStore.saveCustomerDeviceSession(
                    tenantId, customerId, record, Math.max(1, maxOnlineDevices), 2592000L
            );

            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .type(new JOSEObjectType("at+jwt"))
                    .keyID(TQ_KID)
                    .build();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(TQ_ISSUER)
                    .audience(List.of(TQ_CUSTOMER_AUDIENCE))
                    .subject("c:" + customerId)
                    .jwtID(atJti)
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(atExp))
                    .claim("sub_type", "CUSTOMER")
                    .claim("tid", tenantId)
                    .claim("cid", customerId)
                    .claim("sid", effSid)
                    .claim("ch", normChannel)
                    .claim("did", normDeviceId)
                    .claim("email", email == null ? "" : email)
                    .claim("phone", phone == null ? "" : phone)
                    .claim("nickname", nickname == null ? "" : nickname)
                    .claim("edu", eduVerified)
                    .claim("app", effApp)
                    .build();
            SignedJWT jwt = new SignedJWT(header, claims);
            jwt.sign(new RSASSASigner((RSAPrivateKey) TQ_KEY_PAIR.getPrivate()));
            return new IssuedCustomerSessionToken(jwt.serialize(), effSid, atJti, evicted);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
