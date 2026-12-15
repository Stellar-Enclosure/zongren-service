package top.egon.cola.tianshi.zongren.infrastructure.persistence;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import top.egon.cola.tianshi.zongren.domain.gateway.OAuthCodeGateway;
import top.egon.cola.tianshi.zongren.domain.model.OAuthAuthorizationCode;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static top.egon.cola.tianshi.zongren.infrastructure.persistence.JdbcTimestampHelper.readInstant;
import static top.egon.cola.tianshi.zongren.infrastructure.persistence.JdbcTimestampHelper.toUtcOffset;

@Repository
@RequiredArgsConstructor
public class JdbcOAuthCodeGateway implements OAuthCodeGateway {

    private static final RowMapper<OAuthAuthorizationCode> ROW_MAPPER = (rs, rowNum) -> OAuthAuthorizationCode.builder()
            .code(rs.getString("code"))
            .tenantId(rs.getLong("tenant_id"))
            .customerId(rs.getLong("customer_id"))
            .clientId(rs.getString("client_id"))
            .appCode(rs.getString("app_code"))
            .redirectUri(rs.getString("redirect_uri"))
            .codeChallenge(rs.getString("code_challenge"))
            .codeChallengeMethod(rs.getString("code_challenge_method"))
            .scope(rs.getString("scope"))
            .channel(rs.getString("channel"))
            .deviceId(rs.getString("device_id"))
            .deviceName(rs.getString("device_name"))
            .expiresAt(readInstant(rs, "expires_at"))
            .consumed(rs.getBoolean("consumed"))
            .createdAt(readInstant(rs, "created_at"))
            .build();

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void save(OAuthAuthorizationCode authCode) {
        Instant now = authCode.getCreatedAt() != null ? authCode.getCreatedAt() : Instant.now();
        jdbcTemplate.update("""
                        INSERT INTO zr_oauth_code (
                            code, tenant_id, customer_id, client_id, app_code, redirect_uri,
                            code_challenge, code_challenge_method, scope, channel, device_id, device_name,
                            expires_at, consumed, created_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                authCode.getCode(),
                authCode.getTenantId(),
                authCode.getCustomerId(),
                authCode.getClientId(),
                authCode.getAppCode(),
                authCode.getRedirectUri(),
                authCode.getCodeChallenge(),
                authCode.getCodeChallengeMethod(),
                authCode.getScope(),
                authCode.getChannel(),
                authCode.getDeviceId(),
                authCode.getDeviceName() == null ? "" : authCode.getDeviceName(),
                toUtcOffset(authCode.getExpiresAt()),
                false,
                toUtcOffset(now)
        );
    }

    @Override
    public Optional<OAuthAuthorizationCode> consumeValidCode(String code, Instant now) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String trimmed = code.trim();
        int updated = jdbcTemplate.update(
                "UPDATE zr_oauth_code SET consumed = TRUE WHERE code = ? AND consumed = FALSE AND expires_at > ?",
                trimmed,
                toUtcOffset(now)
        );
        if (updated == 0) {
            return Optional.empty();
        }
        List<OAuthAuthorizationCode> rows = jdbcTemplate.query(
                "SELECT * FROM zr_oauth_code WHERE code = ?",
                ROW_MAPPER,
                trimmed
        );
        return rows.stream().findFirst();
    }
}
