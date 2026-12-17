package top.egon.cola.tianshi.zongren.auth.starter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.redisson.api.RMap;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ZongrenAuthStarterTest {

    private static RSAPrivateKey privateKey1;
    private static RSAPublicKey publicKey1;
    private static RSAPrivateKey privateKey2;
    private static RSAPublicKey publicKey2;

    @BeforeAll
    static void initKeys() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp1 = kpg.generateKeyPair();
        privateKey1 = (RSAPrivateKey) kp1.getPrivate();
        publicKey1 = (RSAPublicKey) kp1.getPublic();
        KeyPair kp2 = kpg.generateKeyPair();
        privateKey2 = (RSAPrivateKey) kp2.getPrivate();
        publicKey2 = (RSAPublicKey) kp2.getPublic();
    }

    @Test
    void verifiesValidCustomerAccessTokenIncludingEmailAndPhoneClaims() throws Exception {
        Instant now = Instant.parse("2026-12-17T08:00:00Z");
        ZongrenAuthProperties props = new ZongrenAuthProperties();
        ZongrenCustomerJwtVerifier verifier = new ZongrenCustomerJwtVerifier(
                props,
                () -> Map.of("zr-key-1", publicKey1),
                (tid, cid, ch, did, jti, checkNow) -> tid == 1L && cid == 1001L
                        && "desktop".equals(ch) && "mac-01".equals(did) && "jti-ok".equals(jti),
                Clock.fixed(now, ZoneOffset.UTC)
        );

        String jwt = signToken(
                privateKey1, "zr-key-1", "at+jwt",
                "https://zongren.stellar.internal", List.of("stellar-toc"),
                "c:1001", "CUSTOMER", "access",
                1L, 1001L, "alice@tsinghua.edu.cn", "+8613800138000", "Alice", true,
                "smart-reader", "desktop", "mac-01", "sid-01", "jti-ok",
                now.minusSeconds(10), now.plusSeconds(1800)
        );

        assertThat(verifier.isCustomerJwt(jwt)).isTrue();
        ZongrenCustomerPrincipalVO principal = verifier.verifyAccessToken(jwt);
        assertThat(principal.tenantId()).isEqualTo(1L);
        assertThat(principal.customerId()).isEqualTo(1001L);
        assertThat(principal.email()).isEqualTo("alice@tsinghua.edu.cn");
        assertThat(principal.phoneE164()).isEqualTo("+8613800138000");
        assertThat(principal.nickname()).isEqualTo("Alice");
        assertThat(principal.eduVerified()).isTrue();
        assertThat(principal.appCode()).isEqualTo("smart-reader");
        assertThat(principal.channel()).isEqualTo("desktop");
        assertThat(principal.deviceId()).isEqualTo("mac-01");
        assertThat(principal.sessionId()).isEqualTo("sid-01");
        assertThat(principal.jti()).isEqualTo("jti-ok");
    }

    @Test
    void rejectsRefreshTokensExpiredTokensAndRevokedSessions() throws Exception {
        Instant now = Instant.parse("2026-12-17T08:00:00Z");
        ZongrenAuthProperties props = new ZongrenAuthProperties();
        ZongrenCustomerJwtVerifier verifier = new ZongrenCustomerJwtVerifier(
                props,
                () -> Map.of("zr-key-1", publicKey1),
                (tid, cid, ch, did, jti, checkNow) -> "jti-live".equals(jti),
                Clock.fixed(now, ZoneOffset.UTC)
        );

        String rtJwt = signToken(
                privateKey1, "zr-key-1", "rt+jwt",
                "https://zongren.stellar.internal", List.of("stellar-toc"),
                "c:1001", "CUSTOMER", "refresh",
                1L, 1001L, "a@example.com", "", "A", false,
                "smart-reader", "web", "web-1", "sid-1", "jti-live",
                now.minusSeconds(10), now.plusSeconds(1800)
        );
        assertThatThrownBy(() -> verifier.verifyAccessToken(rtJwt))
                .isInstanceOf(ZongrenJwtVerificationException.class)
                .extracting("errorCode")
                .isEqualTo("TOKEN_TYPE_INVALID");

        String legacyRefreshJwt = signToken(
                privateKey1, "zr-key-1", "refresh+jwt",
                "https://zongren.stellar.internal", List.of("stellar-toc"),
                "c:1001", "CUSTOMER", "access",
                1L, 1001L, "a@example.com", "", "A", false,
                "smart-reader", "web", "web-1", "sid-1", "jti-live",
                now.minusSeconds(10), now.plusSeconds(1800)
        );
        assertThatThrownBy(() -> verifier.verifyAccessToken(legacyRefreshJwt))
                .isInstanceOf(ZongrenJwtVerificationException.class)
                .extracting("errorCode")
                .isEqualTo("TOKEN_TYPE_INVALID");

        String wrongUseJwt = signToken(
                privateKey1, "zr-key-1", "at+jwt",
                "https://zongren.stellar.internal", List.of("stellar-toc"),
                "c:1001", "CUSTOMER", "refresh",
                1L, 1001L, "a@example.com", "", "A", false,
                "smart-reader", "web", "web-1", "sid-1", "jti-live",
                now.minusSeconds(10), now.plusSeconds(1800)
        );
        assertThatThrownBy(() -> verifier.verifyAccessToken(wrongUseJwt))
                .isInstanceOf(ZongrenJwtVerificationException.class)
                .extracting("errorCode")
                .isEqualTo("TOKEN_USE_INVALID");

        String expiredJwt = signToken(
                privateKey1, "zr-key-1", "at+jwt",
                "https://zongren.stellar.internal", List.of("stellar-toc"),
                "c:1001", "CUSTOMER", "access",
                1L, 1001L, "a@example.com", "", "A", false,
                "smart-reader", "web", "web-1", "sid-1", "jti-live",
                now.minusSeconds(600), now.minusSeconds(120)
        );
        assertThatThrownBy(() -> verifier.verifyAccessToken(expiredJwt))
                .isInstanceOf(ZongrenJwtVerificationException.class)
                .extracting("errorCode")
                .isEqualTo("TOKEN_EXPIRED");

        String revokedJwt = signToken(
                privateKey1, "zr-key-1", "at+jwt",
                "https://zongren.stellar.internal", List.of("stellar-toc"),
                "c:1001", "CUSTOMER", "access",
                1L, 1001L, "a@example.com", "", "A", false,
                "smart-reader", "web", "web-1", "sid-1", "jti-kicked",
                now.minusSeconds(10), now.plusSeconds(1800)
        );
        assertThatThrownBy(() -> verifier.verifyAccessToken(revokedJwt))
                .isInstanceOf(ZongrenJwtVerificationException.class)
                .extracting("errorCode")
                .isEqualTo("CUSTOMER_SESSION_REVOKED");

        // Signature-only verification skips Redis session checker
        assertThat(verifier.verifyAccessTokenSignatureOnly(revokedJwt).jti()).isEqualTo("jti-kicked");

        // Non-customer staff token is rejected by isCustomerJwt
        String staffJwt = signToken(
                privateKey1, "tq-key-1", "at+jwt",
                "https://tianquan.stellar.internal", List.of("stellar-admin"),
                "u:9", "STAFF", "access",
                1L, 9L, "ops@corp.internal", "", "Ops", false,
                "portal", "web", "web-9", "sid-9", "jti-staff",
                now.minusSeconds(10), now.plusSeconds(1800)
        );
        assertThat(verifier.isCustomerJwt(staffJwt)).isFalse();
        assertThatThrownBy(() -> verifier.verifyAccessToken(staffJwt))
                .isInstanceOf(ZongrenJwtVerificationException.class)
                .extracting("errorCode")
                .isEqualTo("TOKEN_ISSUER_MISMATCH");
    }

    @Test
    void reloadsJwksOnUnknownKidAfterMinInterval() throws Exception {
        AtomicReference<Instant> clockRef = new AtomicReference<>(Instant.parse("2026-12-17T08:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return clockRef.get();
            }
        };

        AtomicInteger loads = new AtomicInteger();
        ZongrenJwksKeySource keySource = () -> {
            int count = loads.incrementAndGet();
            return count == 1
                    ? Map.of("zr-key-1", publicKey1)
                    : Map.of("zr-key-1", publicKey1, "zr-key-2", publicKey2);
        };

        ZongrenAuthProperties props = new ZongrenAuthProperties();
        props.setJwksRefreshMinInterval(Duration.ofSeconds(5));
        ZongrenCustomerJwtVerifier verifier = new ZongrenCustomerJwtVerifier(
                props, keySource, ZongrenSessionChecker.ALWAYS_ACTIVE, mutableClock
        );

        String token1 = signToken(
                privateKey1, "zr-key-1", "at+jwt",
                "https://zongren.stellar.internal", List.of("stellar-toc"),
                "c:77", "CUSTOMER", "access",
                1L, null, "u@example.com", "", "U", false,
                "smart-reader", "desktop", "d-1", "s-1", "j-1",
                clockRef.get().minusSeconds(5), clockRef.get().plusSeconds(600)
        );
        assertThat(verifier.verifyAccessToken(token1).customerId()).isEqualTo(77L);
        assertThat(loads.get()).isEqualTo(1);

        // Advance past min refresh interval so rotated kid triggers refresh
        clockRef.set(clockRef.get().plusSeconds(10));
        String token2 = signToken(
                privateKey2, "zr-key-2", "at+jwt",
                "https://zongren.stellar.internal", List.of("stellar-toc"),
                "c:88", "CUSTOMER", "access",
                1L, 88L, "u2@example.com", "", "U2", false,
                "smart-reader", "desktop", "d-2", "s-2", "j-2",
                clockRef.get().minusSeconds(5), clockRef.get().plusSeconds(600)
        );
        assertThat(verifier.verifyAccessToken(token2).customerId()).isEqualTo(88L);
        assertThat(loads.get()).isEqualTo(2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void redissonSessionCheckerValidatesActiveSlotGraceWindowAndRevocation() {
        RedissonClient redisson = mock(RedissonClient.class);
        RMap<String, String> map = mock(RMap.class);
        when(redisson.<String, String>getMap("stellar:zr:sess:1:55", StringCodec.INSTANCE)).thenReturn(map);

        Instant now = Instant.parse("2026-12-17T08:00:00Z");
        long graceUntil = now.getEpochSecond() + 30L;
        String activeJson = """
                {
                  "sessionId": "sid-55",
                  "accessJti": "jti-current",
                  "accessJtiPrev": "jti-prev",
                  "accessPrevExpEpochSec": %d,
                  "refreshExpiresAt": "2026-12-18T08:00:00Z"
                }
                """.formatted(graceUntil);
        when(map.get("desktop:mac-55")).thenReturn(activeJson);

        RedissonZongrenSessionChecker checker = new RedissonZongrenSessionChecker(redisson, new ObjectMapper());
        assertThat(checker.isCustomerSessionActive(1L, 55L, "desktop", "mac-55", "jti-current", now)).isTrue();
        assertThat(checker.isCustomerSessionActive(1L, 55L, "DESKTOP", "mac-55", "jti-current", now)).isTrue();
        assertThat(checker.isCustomerSessionActive(1L, 55L, "desktop", "mac-55", "jti-prev", now)).isTrue();
        assertThat(checker.isCustomerSessionActive(1L, 55L, "desktop", "mac-55", "jti-prev", now.plusSeconds(61))).isFalse();
        assertThat(checker.isCustomerSessionActive(1L, 55L, "desktop", "mac-55", "jti-other", now)).isFalse();

        // Expired refreshExpiresAt or revoked=true must be rejected
        assertThat(checker.evaluateSlotPayload(
                "{\"accessJti\":\"jti-current\",\"revoked\":true,\"refreshExpiresAt\":\"2026-12-18T08:00:00Z\"}",
                "jti-current", now, "k"
        )).isFalse();
        assertThat(checker.evaluateSlotPayload(
                "{\"accessJti\":\"jti-current\",\"refreshExpiresAt\":\"2026-12-17T07:59:59Z\"}",
                "jti-current", now, "k"
        )).isFalse();
    }

    private static String signToken(
            RSAPrivateKey key,
            String kid,
            String typ,
            String issuer,
            List<String> audience,
            String subject,
            String subType,
            String tokenUse,
            Long tenantId,
            Long customerId,
            String email,
            String phone,
            String nickname,
            boolean edu,
            String app,
            String channel,
            String deviceId,
            String sessionId,
            String jti,
            Instant iat,
            Instant exp
    ) throws Exception {
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .type(new JOSEObjectType(typ))
                .keyID(kid)
                .build();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .audience(audience)
                .subject(subject)
                .jwtID(jti)
                .issueTime(Date.from(iat))
                .notBeforeTime(Date.from(iat))
                .expirationTime(Date.from(exp))
                .claim("sub_type", subType)
                .claim("token_use", tokenUse)
                .claim("tid", tenantId)
                .claim("email", email)
                .claim("phone", phone)
                .claim("nickname", nickname)
                .claim("edu", edu)
                .claim("app", app)
                .claim("ch", channel)
                .claim("did", deviceId)
                .claim("sid", sessionId);
        if (customerId != null) {
            claims.claim("cid", customerId);
        }
        SignedJWT jwt = new SignedJWT(header, claims.build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }
}
