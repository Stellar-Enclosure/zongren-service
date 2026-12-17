package top.egon.cola.tianshi.zongren.auth.starter;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import lombok.extern.slf4j.Slf4j;

import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Slf4j
public class ZongrenCustomerJwtVerifier {

    public static final String EXPECTED_SUB_TYPE = "CUSTOMER";
    public static final String EXPECTED_TOKEN_USE = "access";

    private final ZongrenAuthProperties properties;
    private final ZongrenJwksKeySource keySource;
    private final ZongrenSessionChecker sessionChecker;
    private final Clock clock;

    private volatile Map<String, RSAPublicKey> cachedKeys = Map.of();
    private volatile Instant cacheExpiresAt = Instant.EPOCH;
    private volatile Instant lastRefreshAttempt = Instant.EPOCH;
    private final Object refreshLock = new Object();

    public ZongrenCustomerJwtVerifier(
            ZongrenAuthProperties properties,
            ZongrenJwksKeySource keySource,
            ZongrenSessionChecker sessionChecker,
            Clock clock
    ) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.keySource = Objects.requireNonNull(keySource, "keySource");
        this.sessionChecker = Objects.requireNonNull(sessionChecker, "sessionChecker");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public boolean isCustomerJwt(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return false;
        }
        String trimmed = rawToken.trim();
        if (trimmed.indexOf('.') <= 0) {
            return false;
        }
        try {
            SignedJWT jwt = SignedJWT.parse(trimmed);
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            if (EXPECTED_SUB_TYPE.equalsIgnoreCase(stringClaim(claims, "sub_type"))) {
                return true;
            }
            return properties.getIssuer() != null && properties.getIssuer().equals(claims.getIssuer());
        } catch (Exception ignored) {
            return false;
        }
    }

    public ZongrenCustomerPrincipalVO verifyAccessToken(String rawToken) {
        return verifyInternal(rawToken, true);
    }

    public ZongrenCustomerPrincipalVO verifyAccessTokenSignatureOnly(String rawToken) {
        return verifyInternal(rawToken, false);
    }

    private ZongrenCustomerPrincipalVO verifyInternal(String rawToken, boolean checkSession) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new ZongrenJwtVerificationException("TOKEN_MISSING", "缺少 C 端客户认证令牌", "Missing customer access token");
        }
        final SignedJWT signedJwt;
        final JWTClaimsSet claims;
        try {
            signedJwt = SignedJWT.parse(rawToken.trim());
            claims = signedJwt.getJWTClaimsSet();
        } catch (Exception ex) {
            throw new ZongrenJwtVerificationException("TOKEN_MALFORMED", "客户认证令牌格式无效", "Malformed customer access token");
        }

        if (properties.getIssuer() == null || !properties.getIssuer().equals(claims.getIssuer())) {
            throw new ZongrenJwtVerificationException(
                    "TOKEN_ISSUER_MISMATCH",
                    "仅允许宗人（zongren）签发的 C 端客户令牌访问应用面",
                    "Invalid token issuer for C-end customer plane"
            );
        }

        JWSHeader header = signedJwt.getHeader();
        if (!JWSAlgorithm.RS256.equals(header.getAlgorithm())) {
            throw new ZongrenJwtVerificationException("TOKEN_ALG_UNSUPPORTED", "不支持的客户令牌签名算法", "Unsupported JWT signature algorithm");
        }
        JOSEObjectType typ = header.getType();
        if (typ != null && ("rt+jwt".equalsIgnoreCase(typ.getType()) || "refresh+jwt".equalsIgnoreCase(typ.getType()))) {
            throw new ZongrenJwtVerificationException("TOKEN_TYPE_INVALID", "禁止使用刷新令牌访问接口", "Refresh token is not allowed");
        }

        String kid = header.getKeyID();
        if (kid == null || kid.isBlank()) {
            throw new ZongrenJwtVerificationException("TOKEN_KID_MISSING", "客户令牌缺少密钥标识", "Customer JWT missing kid header");
        }

        RSAPublicKey publicKey = resolvePublicKey(kid);
        try {
            if (!signedJwt.verify(new RSASSAVerifier(publicKey))) {
                throw new ZongrenJwtVerificationException("TOKEN_SIGNATURE_INVALID", "客户令牌签名校验失败", "Customer JWT signature invalid");
            }
        } catch (ZongrenJwtVerificationException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ZongrenJwtVerificationException("TOKEN_SIGNATURE_INVALID", "客户令牌签名校验异常", "Customer JWT verification error");
        }

        List<String> audience = claims.getAudience() != null ? claims.getAudience() : List.of();
        String expectedAudience = properties.getAudience();
        if (expectedAudience != null && !expectedAudience.isBlank() && !audience.contains(expectedAudience.trim())) {
            throw new ZongrenJwtVerificationException("TOKEN_AUDIENCE_MISMATCH", "客户令牌受众不匹配", "Customer JWT audience mismatch");
        }

        if (!EXPECTED_SUB_TYPE.equalsIgnoreCase(stringClaim(claims, "sub_type"))) {
            throw new ZongrenJwtVerificationException("TOKEN_SUB_TYPE_INVALID", "令牌主体类型必须为 CUSTOMER", "JWT sub_type must be CUSTOMER");
        }

        if (!EXPECTED_TOKEN_USE.equalsIgnoreCase(stringClaim(claims, "token_use"))) {
            throw new ZongrenJwtVerificationException("TOKEN_USE_INVALID", "令牌用途必须为 access", "JWT token_use must be access");
        }

        Instant now = clock.instant();
        Duration skew = properties.getClockSkew() != null ? properties.getClockSkew() : Duration.ofSeconds(30);
        Date expDate = claims.getExpirationTime();
        if (expDate == null || now.minus(skew).isAfter(expDate.toInstant())) {
            throw new ZongrenJwtVerificationException("TOKEN_EXPIRED", "客户登录会话已过期", "Customer access token expired");
        }
        Date nbfDate = claims.getNotBeforeTime();
        if (nbfDate != null && now.plus(skew).isBefore(nbfDate.toInstant())) {
            throw new ZongrenJwtVerificationException("TOKEN_NOT_YET_VALID", "客户令牌尚未生效", "Customer access token not yet valid");
        }

        String jti = claims.getJWTID();
        if (jti == null || jti.isBlank()) {
            throw new ZongrenJwtVerificationException("TOKEN_JTI_MISSING", "客户令牌缺少 jti 标识", "Customer JWT missing jti");
        }

        Long tenantId = longClaimOrNull(claims, "tid");
        Long customerId = longClaimOrNull(claims, "cid");
        if (customerId == null || customerId <= 0L) {
            customerId = parseSubjectCustomerId(claims.getSubject());
        }
        if (tenantId == null || tenantId <= 0L || customerId == null || customerId <= 0L) {
            throw new ZongrenJwtVerificationException("TOKEN_CLAIMS_INVALID", "客户令牌缺少有效租户或客户标识", "Customer JWT missing valid tid/cid");
        }

        String email = stringClaim(claims, "email");
        String phone = stringClaim(claims, "phone");
        String nickname = stringClaim(claims, "nickname");
        boolean eduVerified = booleanClaim(claims, "edu");
        String appCode = normalizeAppCode(stringClaim(claims, "app"));
        String channel = stringClaim(claims, "ch");
        String deviceId = stringClaim(claims, "did");
        String sessionId = stringClaim(claims, "sid");

        if (checkSession) {
            boolean sessionActive;
            try {
                sessionActive = sessionChecker.isCustomerSessionActive(tenantId, customerId, channel, deviceId, jti, now);
            } catch (Exception ex) {
                log.error("Failed to verify Zongren session for tid={} cid={}: {}", tenantId, customerId, ex.getMessage());
                throw new ZongrenJwtVerificationException("SESSION_CHECK_FAILED", "客户会话状态核验失败", "Customer session verification failed");
            }
            if (!sessionActive) {
                throw new ZongrenJwtVerificationException(
                        "CUSTOMER_SESSION_REVOKED",
                        "客户设备会话已失效或已被下线，请重新登录",
                        "Customer device session has been revoked or kicked"
                );
            }
        }

        return new ZongrenCustomerPrincipalVO(
                tenantId,
                customerId,
                email,
                phone,
                nickname,
                eduVerified,
                appCode,
                channel,
                deviceId,
                sessionId,
                jti,
                expDate.toInstant()
        );
    }

    private RSAPublicKey resolvePublicKey(String kid) {
        Instant now = clock.instant();
        Map<String, RSAPublicKey> snapshot = this.cachedKeys;
        if (now.isBefore(this.cacheExpiresAt)) {
            RSAPublicKey key = snapshot.get(kid);
            if (key != null) {
                return key;
            }
        }
        synchronized (refreshLock) {
            now = clock.instant();
            if (now.isBefore(this.cacheExpiresAt)) {
                RSAPublicKey existing = this.cachedKeys.get(kid);
                if (existing != null) {
                    return existing;
                }
            }
            Duration minInterval = properties.getJwksRefreshMinInterval() != null
                    ? properties.getJwksRefreshMinInterval()
                    : Duration.ofSeconds(5);
            boolean canRefresh = this.cachedKeys.isEmpty()
                    || !now.isBefore(this.cacheExpiresAt)
                    || !now.isBefore(this.lastRefreshAttempt.plus(minInterval));
            if (canRefresh) {
                this.lastRefreshAttempt = now;
                try {
                    Map<String, RSAPublicKey> loaded = keySource.loadKeys();
                    if (loaded != null && !loaded.isEmpty()) {
                        this.cachedKeys = loaded;
                        Duration ttl = properties.getJwksCacheTtl() != null
                                ? properties.getJwksCacheTtl()
                                : Duration.ofMinutes(10);
                        this.cacheExpiresAt = now.plus(ttl);
                    }
                } catch (Exception ex) {
                    log.warn("Failed to refresh Zongren JWKS keys: {}", ex.getMessage());
                }
            }
            RSAPublicKey resolved = this.cachedKeys.get(kid);
            if (resolved == null) {
                throw new ZongrenJwtVerificationException("TOKEN_KID_UNKNOWN", "未找到匹配的宗人签名公钥", "Unknown Zongren signing key id");
            }
            return resolved;
        }
    }

    private static String normalizeAppCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return "smart-reader";
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private static String stringClaim(JWTClaimsSet claims, String name) {
        Object val = claims.getClaim(name);
        return val == null ? "" : String.valueOf(val).trim();
    }

    private static boolean booleanClaim(JWTClaimsSet claims, String name) {
        Object val = claims.getClaim(name);
        if (val instanceof Boolean b) {
            return b;
        }
        return val != null && "true".equalsIgnoreCase(String.valueOf(val).trim());
    }

    private static Long longClaimOrNull(JWTClaimsSet claims, String name) {
        Object val = claims.getClaim(name);
        if (val instanceof Number n) {
            return n.longValue();
        }
        if (val instanceof String s && !s.isBlank()) {
            return parsePositiveLong(s.trim());
        }
        return null;
    }

    private static Long parseSubjectCustomerId(String subject) {
        if (subject == null || subject.isBlank()) {
            return null;
        }
        String trimmed = subject.trim();
        if (trimmed.startsWith("c:")) {
            return parsePositiveLong(trimmed.substring(2));
        }
        return parsePositiveLong(trimmed);
    }

    private static Long parsePositiveLong(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long parsed = Long.parseLong(raw.trim());
            return parsed > 0L ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
