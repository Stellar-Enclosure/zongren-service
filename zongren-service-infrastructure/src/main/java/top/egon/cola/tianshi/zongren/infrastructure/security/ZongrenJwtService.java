package top.egon.cola.tianshi.zongren.infrastructure.security;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.domain.gateway.CustomerJwtGateway;
import top.egon.cola.tianshi.zongren.domain.model.Customer;
import top.egon.cola.tianshi.zongren.domain.model.IssuedTokenPair;
import top.egon.cola.tianshi.zongren.domain.model.VerifiedCustomerToken;
import top.egon.cola.tianshi.zongren.infrastructure.config.ZongrenProperties;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
public class ZongrenJwtService implements CustomerJwtGateway {

    public static final String TYP_ACCESS = "at+jwt";
    public static final String TYP_REFRESH = "rt+jwt";
    public static final String USE_ACCESS = "access";
    public static final String USE_REFRESH = "refresh";
    public static final String SUB_TYPE_CUSTOMER = "CUSTOMER";

    private final ZongrenProperties properties;
    private final RSAPrivateKey privateKey;
    private final RSAPublicKey publicKey;
    private final RSAKey publicJwk;
    private final Map<String, Object> publicJwksMap;

    public ZongrenJwtService(ZongrenProperties properties) {
        this.properties = properties;
        String kid = properties.getJwt().getKid();
        KeyPair pair = loadOrGenerateKeyPair(
                properties.getJwt().getPrivateKeyPath(),
                properties.getJwt().getPublicKeyPath()
        );
        this.privateKey = (RSAPrivateKey) pair.getPrivate();
        this.publicKey = (RSAPublicKey) pair.getPublic();
        this.publicJwk = new RSAKey.Builder(this.publicKey)
                .keyID(kid)
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .build();
        this.publicJwksMap = new JWKSet(this.publicJwk).toJSONObject(true);
    }

    @Override
    public IssuedTokenPair issueTokenPair(
            Customer customer,
            String appCode,
            String channel,
            String deviceId,
            String sessionId,
            int accessTtlSec,
            int refreshTtlSec,
            Instant now
    ) {
        int effAccessTtl = accessTtlSec > 0 ? accessTtlSec : properties.getJwt().getDefaultAccessTtlSec();
        int effRefreshTtl = refreshTtlSec > 0 ? refreshTtlSec : properties.getJwt().getDefaultRefreshTtlSec();

        String accessJti = UUID.randomUUID().toString();
        String refreshJti = UUID.randomUUID().toString();
        Instant accessExp = now.plusSeconds(effAccessTtl);
        Instant refreshExp = now.plusSeconds(effRefreshTtl);

        String accessToken = signJwt(
                TYP_ACCESS, USE_ACCESS, accessJti, customer, appCode, channel, deviceId, sessionId, now, accessExp
        );
        String refreshToken = signJwt(
                TYP_REFRESH, USE_REFRESH, refreshJti, customer, appCode, channel, deviceId, sessionId, now, refreshExp
        );

        return new IssuedTokenPair(
                accessToken,
                accessJti,
                accessExp,
                effAccessTtl,
                refreshToken,
                refreshJti,
                refreshExp,
                effRefreshTtl
        );
    }

    private String signJwt(
            String typ,
            String tokenUse,
            String jti,
            Customer customer,
            String appCode,
            String channel,
            String deviceId,
            String sessionId,
            Instant issuedAt,
            Instant expiresAt
    ) {
        try {
            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .type(new JOSEObjectType(typ))
                    .keyID(properties.getJwt().getKid())
                    .build();

            long tid = customer.getTenantId() != null ? customer.getTenantId() : 1L;
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(properties.getJwt().getIssuer())
                    .audience(List.of(properties.getJwt().getAudience()))
                    .subject("c:" + customer.getId())
                    .jwtID(jti)
                    .issueTime(Date.from(issuedAt))
                    .notBeforeTime(Date.from(issuedAt))
                    .expirationTime(Date.from(expiresAt))
                    .claim("token_use", tokenUse)
                    .claim("sub_type", SUB_TYPE_CUSTOMER)
                    .claim("tid", tid)
                    .claim("cid", customer.getId())
                    .claim("email", customer.getEmail() == null ? "" : customer.getEmail())
                    .claim("phone", customer.getPhoneE164() == null ? "" : customer.getPhoneE164())
                    .claim("nickname", customer.getNickname())
                    .claim("edu", customer.isEduVerified())
                    .claim("app", appCode)
                    .claim("ch", channel)
                    .claim("did", deviceId)
                    .claim("sid", sessionId)
                    .build();

            SignedJWT jwt = new SignedJWT(header, claims);
            jwt.sign(new RSASSASigner(this.privateKey));
            return jwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign Zongren customer JWT", ex);
        }
    }

    @Override
    public VerifiedCustomerToken verifyAccessToken(String rawToken, Instant now) {
        return verifyToken(rawToken, TYP_ACCESS, USE_ACCESS, now);
    }

    @Override
    public VerifiedCustomerToken verifyRefreshToken(String rawToken, Instant now) {
        return verifyToken(rawToken, TYP_REFRESH, USE_REFRESH, now);
    }

    private VerifiedCustomerToken verifyToken(String rawToken, String expectedTyp, String expectedUse, Instant now) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new ZongrenBizException(401, "err.token_missing");
        }
        try {
            SignedJWT jwt = SignedJWT.parse(rawToken.trim());
            JWSHeader header = jwt.getHeader();
            if (!JWSAlgorithm.RS256.equals(header.getAlgorithm())) {
                throw new ZongrenBizException(401, "err.token_invalid");
            }
            if (header.getType() == null || !expectedTyp.equalsIgnoreCase(header.getType().getType())) {
                throw new ZongrenBizException(401, "err.token_invalid");
            }
            if (!jwt.verify(new RSASSAVerifier(this.publicKey))) {
                throw new ZongrenBizException(401, "err.token_invalid");
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            if (!properties.getJwt().getIssuer().equals(claims.getIssuer())) {
                throw new ZongrenBizException(401, "err.token_invalid");
            }
            List<String> aud = claims.getAudience();
            if (aud == null || !aud.contains(properties.getJwt().getAudience())) {
                throw new ZongrenBizException(401, "err.token_invalid");
            }
            String subType = stringClaim(claims, "sub_type");
            String tokenUse = stringClaim(claims, "token_use");
            if (!SUB_TYPE_CUSTOMER.equals(subType) || !expectedUse.equals(tokenUse)) {
                throw new ZongrenBizException(401, "err.token_invalid");
            }
            Date exp = claims.getExpirationTime();
            int skew = Math.max(0, properties.getJwt().getClockSkewSec());
            if (exp == null || now.minusSeconds(skew).isAfter(exp.toInstant())) {
                throw new ZongrenBizException(401, "err.token_invalid");
            }

            Long tenantId = longClaim(claims, "tid");
            Long customerId = longClaim(claims, "cid");
            String jti = claims.getJWTID();
            String sessionId = stringClaim(claims, "sid");
            String channel = stringClaim(claims, "ch");
            String deviceId = stringClaim(claims, "did");
            if (tenantId == null || customerId == null || jti == null || jti.isBlank() || sessionId.isBlank()) {
                throw new ZongrenBizException(401, "err.token_invalid");
            }
            return new VerifiedCustomerToken(
                    tokenUse,
                    tenantId,
                    customerId,
                    stringClaim(claims, "email"),
                    stringClaim(claims, "phone"),
                    stringClaim(claims, "nickname"),
                    Boolean.TRUE.equals(claims.getClaim("edu")),
                    stringClaim(claims, "app"),
                    channel,
                    deviceId,
                    sessionId,
                    jti,
                    exp.toInstant()
            );
        } catch (ZongrenBizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ZongrenBizException(401, "err.token_invalid");
        }
    }

    @Override
    public boolean isCustomerJwt(String rawToken) {
        if (rawToken == null || rawToken.isBlank() || rawToken.indexOf('.') <= 0) {
            return false;
        }
        try {
            SignedJWT jwt = SignedJWT.parse(rawToken.trim());
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            return properties.getJwt().getIssuer().equals(claims.getIssuer())
                    || SUB_TYPE_CUSTOMER.equals(String.valueOf(claims.getClaim("sub_type")));
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override
    public String getIssuer() {
        return properties.getJwt().getIssuer();
    }

    @Override
    public Map<String, Object> getPublicJwks() {
        return publicJwksMap;
    }

    @Override
    public Map<String, Object> getOpenIdConfiguration(String publicBaseUrl) {
        String base = (publicBaseUrl == null || publicBaseUrl.isBlank())
                ? properties.getJwt().getIssuer()
                : publicBaseUrl.replaceAll("/+$", "");
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("issuer", properties.getJwt().getIssuer());
        doc.put("authorization_endpoint", base + "/oauth2/authorize");
        doc.put("token_endpoint", base + "/oauth2/token");
        doc.put("jwks_uri", base + "/.well-known/jwks.json");
        doc.put("userinfo_endpoint", base + "/api/v1/zongren/app/me");
        doc.put("response_types_supported", List.of("code"));
        doc.put("grant_types_supported", List.of("authorization_code", "refresh_token"));
        doc.put("subject_types_supported", List.of("public"));
        doc.put("id_token_signing_alg_values_supported", List.of("RS256"));
        doc.put("token_endpoint_auth_methods_supported", List.of("none"));
        doc.put("code_challenge_methods_supported", List.of("S256"));
        doc.put("scopes_supported", List.of("openid", "profile", "email", "phone", "offline_access"));
        return doc;
    }

    private static String stringClaim(JWTClaimsSet claims, String key) {
        Object val = claims.getClaim(key);
        return val == null ? "" : String.valueOf(val).trim();
    }

    private static Long longClaim(JWTClaimsSet claims, String key) {
        Object val = claims.getClaim(key);
        if (val instanceof Number n) {
            return n.longValue();
        }
        if (val instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static KeyPair loadOrGenerateKeyPair(String privateKeyPath, String publicKeyPath) {
        if (privateKeyPath != null && !privateKeyPath.isBlank()) {
            Path privPath = Path.of(privateKeyPath.trim());
            if (Files.isReadable(privPath)) {
                try {
                    String privPem = Files.readString(privPath, StandardCharsets.UTF_8);
                    byte[] privDer = decodePem(privPem);
                    KeyFactory kf = KeyFactory.getInstance("RSA");
                    RSAPrivateKey privKey = (RSAPrivateKey) kf.generatePrivate(new PKCS8EncodedKeySpec(privDer));
                    RSAPublicKey pubKey;
                    if (publicKeyPath != null && !publicKeyPath.isBlank() && Files.isReadable(Path.of(publicKeyPath.trim()))) {
                        String pubPem = Files.readString(Path.of(publicKeyPath.trim()), StandardCharsets.UTF_8);
                        pubKey = (RSAPublicKey) kf.generatePublic(new X509EncodedKeySpec(decodePem(pubPem)));
                    } else if (privKey instanceof RSAPrivateCrtKey crtKey) {
                        pubKey = (RSAPublicKey) kf.generatePublic(
                                new RSAPublicKeySpec(crtKey.getModulus(), crtKey.getPublicExponent())
                        );
                    } else {
                        throw new IllegalStateException("RSA private key is not CRT and no public key PEM path was supplied");
                    }
                    log.info("Zongren RS256 signing key loaded from configured PEM path");
                    return new KeyPair(pubKey, privKey);
                } catch (Exception ex) {
                    throw new IllegalStateException("Failed to load Zongren RSA PEM key from configured path", ex);
                }
            }
        }
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(2048);
            KeyPair generated = kpg.generateKeyPair();
            log.info("Zongren RS256 signing key initialized with ephemeral 2048-bit RSA keypair (no PEM file mounted)");
            return generated;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate ephemeral RSA keypair", ex);
        }
    }

    private static byte[] decodePem(String pem) {
        String stripped = pem
                .replaceAll("-----BEGIN [A-Z0-9 ]+-----", "")
                .replaceAll("-----END [A-Z0-9 ]+-----", "")
                .replaceAll("\\s+", "");
        return Base64.getDecoder().decode(stripped);
    }
}
