package top.egon.cola.tianshi.zongren.infrastructure.persistence;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import top.egon.cola.tianshi.zongren.domain.gateway.ClientAppGateway;
import top.egon.cola.tianshi.zongren.domain.model.ClientApp;

import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static top.egon.cola.tianshi.zongren.infrastructure.persistence.JdbcTimestampHelper.readInstant;
import static top.egon.cola.tianshi.zongren.infrastructure.persistence.JdbcTimestampHelper.toUtcOffset;

@Repository
@RequiredArgsConstructor
public class JdbcClientAppGateway implements ClientAppGateway {

    private static final RowMapper<ClientApp> ROW_MAPPER = (rs, rowNum) -> ClientApp.builder()
            .id(rs.getLong("id"))
            .tenantId(rs.getLong("tenant_id"))
            .appCode(rs.getString("app_code"))
            .clientId(rs.getString("client_id"))
            .appNameZh(rs.getString("app_name_zh"))
            .appNameEn(rs.getString("app_name_en"))
            .clientType(rs.getString("client_type"))
            .redirectUris(rs.getString("redirect_uris"))
            .allowedChannels(rs.getString("allowed_channels"))
            .defaultMaxDevices(rs.getInt("default_max_devices"))
            .accessTtlSec(rs.getInt("access_ttl_sec"))
            .refreshTtlSec(rs.getInt("refresh_ttl_sec"))
            .status(rs.getString("status"))
            .createdAt(readInstant(rs, "created_at"))
            .updatedAt(readInstant(rs, "updated_at"))
            .build();

    private final JdbcTemplate jdbcTemplate;

    @Override
    public Optional<ClientApp> findByClientId(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return Optional.empty();
        }
        List<ClientApp> list = jdbcTemplate.query(
                "SELECT * FROM zr_client_app WHERE client_id = ?",
                ROW_MAPPER,
                clientId.trim()
        );
        return list.stream().findFirst();
    }

    @Override
    public Optional<ClientApp> findFirstByAppCode(long tenantId, String appCode) {
        if (appCode == null || appCode.isBlank()) {
            return Optional.empty();
        }
        List<ClientApp> list = jdbcTemplate.query(
                "SELECT * FROM zr_client_app WHERE tenant_id = ? AND app_code = ? ORDER BY id ASC LIMIT 1",
                ROW_MAPPER,
                tenantId,
                appCode.trim()
        );
        return list.stream().findFirst();
    }

    @Override
    public Optional<ClientApp> findById(long id) {
        List<ClientApp> list = jdbcTemplate.query(
                "SELECT * FROM zr_client_app WHERE id = ?",
                ROW_MAPPER,
                id
        );
        return list.stream().findFirst();
    }

    @Override
    public List<ClientApp> listByTenant(long tenantId) {
        return jdbcTemplate.query(
                "SELECT * FROM zr_client_app WHERE tenant_id = ? ORDER BY id ASC",
                ROW_MAPPER,
                tenantId
        );
    }

    @Override
    public ClientApp create(ClientApp app) {
        Instant now = app.getCreatedAt() != null ? app.getCreatedAt() : Instant.now();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        String sql = """
                INSERT INTO zr_client_app (
                    tenant_id, app_code, client_id, app_name_zh, app_name_en,
                    client_type, redirect_uris, allowed_channels, default_max_devices,
                    access_ttl_sec, refresh_ttl_sec, status, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, new String[]{"id"});
            ps.setLong(1, app.getTenantId());
            ps.setString(2, app.getAppCode());
            ps.setString(3, app.getClientId());
            ps.setString(4, app.getAppNameZh());
            ps.setString(5, app.getAppNameEn());
            ps.setString(6, app.getClientType());
            ps.setString(7, app.getRedirectUris());
            ps.setString(8, app.getAllowedChannels());
            ps.setInt(9, app.getDefaultMaxDevices());
            ps.setInt(10, app.getAccessTtlSec());
            ps.setInt(11, app.getRefreshTtlSec());
            ps.setString(12, app.getStatus());
            ps.setObject(13, toUtcOffset(now));
            ps.setObject(14, toUtcOffset(now));
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("Failed to retrieve generated id for zr_client_app");
        }
        return findById(key.longValue()).orElseThrow();
    }

    @Override
    public ClientApp update(ClientApp app) {
        Instant now = app.getUpdatedAt() != null ? app.getUpdatedAt() : Instant.now();
        jdbcTemplate.update("""
                        UPDATE zr_client_app
                        SET app_code = ?,
                            client_id = ?,
                            app_name_zh = ?,
                            app_name_en = ?,
                            client_type = ?,
                            redirect_uris = ?,
                            allowed_channels = ?,
                            default_max_devices = ?,
                            access_ttl_sec = ?,
                            refresh_ttl_sec = ?,
                            status = ?,
                            updated_at = ?
                        WHERE id = ?
                        """,
                app.getAppCode(),
                app.getClientId(),
                app.getAppNameZh(),
                app.getAppNameEn(),
                app.getClientType(),
                app.getRedirectUris(),
                app.getAllowedChannels(),
                app.getDefaultMaxDevices(),
                app.getAccessTtlSec(),
                app.getRefreshTtlSec(),
                app.getStatus(),
                toUtcOffset(now),
                app.getId()
        );
        return findById(app.getId()).orElseThrow();
    }

    @Override
    public long countActiveByTenant(long tenantId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM zr_client_app WHERE tenant_id = ? AND status = 'ACTIVE'",
                Long.class,
                tenantId
        );
        return count == null ? 0L : count;
    }
}
