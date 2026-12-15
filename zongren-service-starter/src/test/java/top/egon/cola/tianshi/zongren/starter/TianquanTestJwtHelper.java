package top.egon.cola.tianshi.zongren.starter;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import top.egon.cola.platform.tianquan.auth.starter.TianquanJwtVerifier;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@TestConfiguration(proxyBeanMethods = false)
class TianquanTestJwtHelper {

    static final String TQ_KID = "tq-test-rs256-key";
    static final String TQ_ISSUER = "https://tianquan.stellar.internal";

    private static final KeyPair TQ_KEY_PAIR;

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

    static String issueStaffToken(long tenantId, long userId, String username, boolean superAdmin) {
        try {
            Instant now = Instant.now();
            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .type(new JOSEObjectType("at+jwt"))
                    .keyID(TQ_KID)
                    .build();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(TQ_ISSUER)
                    .subject(String.valueOf(userId))
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(900)))
                    .claim("sub_type", "USER")
                    .claim("tid", tenantId)
                    .claim("tcode", "control")
                    .claim("sid", "tq-sess-" + userId)
                    .claim("ch", "web")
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
}
