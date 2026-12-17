package top.egon.cola.tianshi.zongren.infrastructure.persistence;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScopeContext;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScopeSqlHelper;
import top.egon.cola.tianshi.zongren.domain.gateway.DeviceSessionGateway;
import top.egon.cola.tianshi.zongren.domain.model.DeviceSession;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static top.egon.cola.tianshi.zongren.infrastructure.persistence.JdbcTimestampHelper.readInstant;
import static top.egon.cola.tianshi.zongren.infrastructure.persistence.JdbcTimestampHelper.toUtcOffset;

@Repository
@RequiredArgsConstructor
public class JdbcDeviceSessionGateway implements DeviceSessionGateway {

    private static final RowMapper<DeviceSession> ROW_MAPPER = (rs, rowNum) -> DeviceSession.builder()
            .id(rs.getLong("id"))
            .sessionId(rs.getString("session_id"))
            .tenantId(rs.getLong("tenant_id"))
            .customerId(rs.getLong("customer_id"))
            .email(rs.getString("email"))
            .appCode(rs.getString("app_code"))
            .channel(rs.getString("channel"))
            .deviceId(rs.getString("device_id"))
            .deviceName(rs.getString("device_name"))
            .platform(rs.getString("platform"))
            .ipAddress(rs.getString("ip_address"))
            .loginAt(readInstant(rs, "login_at"))
            .lastActiveAt(readInstant(rs, "last_active_at"))
            .expiresAt(readInstant(rs, "expires_at"))
            .revoked(rs.getBoolean("revoked"))
            .revokedReason(rs.getString("revoked_reason"))
            .revokedAt(readInstant(rs, "revoked_at"))
            .build();

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void create(DeviceSession session) {
        jdbcTemplate.update("""
                        INSERT INTO zr_device_session (
                            session_id, tenant_id, customer_id, email, app_code, channel,
                            device_id, device_name, platform, ip_address,
                            login_at, last_active_at, expires_at, revoked, revoked_reason, revoked_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                session.getSessionId(),
                session.getTenantId(),
                session.getCustomerId(),
                session.getEmail() == null ? "" : session.getEmail(),
                session.getAppCode(),
                session.getChannel(),
                session.getDeviceId(),
                session.getDeviceName() == null ? "" : session.getDeviceName(),
                session.getPlatform() == null ? "" : session.getPlatform(),
                session.getIpAddress() == null ? "" : session.getIpAddress(),
                toUtcOffset(session.getLoginAt()),
                toUtcOffset(session.getLastActiveAt()),
                toUtcOffset(session.getExpiresAt()),
                session.isRevoked(),
                session.getRevokedReason() == null ? "" : session.getRevokedReason(),
                toUtcOffset(session.getRevokedAt())
        );
    }

    @Override
    public Optional<DeviceSession> findBySessionId(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return Optional.empty();
        }
        List<DeviceSession> list = jdbcTemplate.query(
                "SELECT * FROM zr_device_session WHERE session_id = ?",
                ROW_MAPPER,
                sessionId.trim()
        );
        return list.stream().findFirst();
    }

    @Override
    public List<DeviceSession> listByCustomer(long tenantId, long customerId) {
        return jdbcTemplate.query(
                "SELECT * FROM zr_device_session WHERE tenant_id = ? AND customer_id = ? ORDER BY last_active_at DESC, id DESC LIMIT 50",
                ROW_MAPPER,
                tenantId,
                customerId
        );
    }

    @Override
    public List<DeviceSession> queryAdminSessions(long tenantId, String email, String appCode, boolean activeOnly, Instant now) {
        StringBuilder sql = new StringBuilder("SELECT * FROM zr_device_session WHERE tenant_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(tenantId);

        if (email != null && !email.isBlank()) {
            sql.append(" AND LOWER(email) LIKE ?");
            params.add("%" + email.trim().toLowerCase(Locale.ROOT) + "%");
        }
        if (appCode != null && !appCode.isBlank()) {
            sql.append(" AND app_code = ?");
            params.add(appCode.trim().toLowerCase(Locale.ROOT));
        }
        if (activeOnly) {
            sql.append(" AND revoked = FALSE AND expires_at > ?");
            params.add(toUtcOffset(now));
        }
        TianquanDataScopeSqlHelper.appendReadPredicate(
                sql, params, TianquanDataScopeSqlHelper.SqlColumns.standard(null)
        );
        sql.append(" ORDER BY last_active_at DESC, id DESC LIMIT 200");
        return jdbcTemplate.query(sql.toString(), ROW_MAPPER, params.toArray());
    }

    @Override
    public void touchSession(String sessionId, Instant lastActiveAt, Instant expiresAt) {
        jdbcTemplate.update(
                "UPDATE zr_device_session SET last_active_at = ?, expires_at = ? WHERE session_id = ? AND revoked = FALSE",
                toUtcOffset(lastActiveAt),
                toUtcOffset(expiresAt),
                sessionId
        );
    }

    private record ScopeOwner(Long orgId, Long deptId, String createUserId) {
    }

    @Override
    public void revokeBySessionId(String sessionId, String reason, Instant revokedAt) {
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        if (TianquanDataScopeContext.currentActionScope() != null) {
            List<ScopeOwner> owners = jdbcTemplate.query(
                    "SELECT org_id, dept_id, create_user_id FROM zr_device_session WHERE session_id = ?",
                    (rs, rowNum) -> new ScopeOwner(rs.getLong("org_id"), rs.getLong("dept_id"), rs.getString("create_user_id")),
                    sessionId
            );
            if (!owners.isEmpty()) {
                ScopeOwner owner = owners.getFirst();
                TianquanDataScopeContext.assertWriteAllowed(owner.orgId(), owner.deptId(), null, owner.createUserId());
            }
        }
        jdbcTemplate.update("""
                        UPDATE zr_device_session
                        SET revoked = TRUE,
                            revoked_reason = ?,
                            revoked_at = ?
                        WHERE session_id = ? AND revoked = FALSE
                        """,
                reason == null ? "REVOKED" : reason,
                toUtcOffset(revokedAt),
                sessionId
        );
    }

    @Override
    public void revokeActiveByCustomerAndSlot(
            long tenantId,
            long customerId,
            String channel,
            String deviceId,
            String excludeSessionId,
            String reason,
            Instant revokedAt
    ) {
        if (excludeSessionId != null && !excludeSessionId.isBlank()) {
            jdbcTemplate.update("""
                            UPDATE zr_device_session
                            SET revoked = TRUE,
                                revoked_reason = ?,
                                revoked_at = ?
                            WHERE tenant_id = ? AND customer_id = ? AND channel = ? AND device_id = ?
                              AND revoked = FALSE AND session_id <> ?
                            """,
                    reason == null ? "REPLACED_SAME_DEVICE" : reason,
                    toUtcOffset(revokedAt),
                    tenantId,
                    customerId,
                    channel,
                    deviceId,
                    excludeSessionId
            );
            return;
        }
        jdbcTemplate.update("""
                        UPDATE zr_device_session
                        SET revoked = TRUE,
                            revoked_reason = ?,
                            revoked_at = ?
                        WHERE tenant_id = ? AND customer_id = ? AND channel = ? AND device_id = ?
                          AND revoked = FALSE
                        """,
                reason == null ? "DEVICE_REVOKED" : reason,
                toUtcOffset(revokedAt),
                tenantId,
                customerId,
                channel,
                deviceId
        );
    }

    @Override
    public void revokeAllByCustomer(long tenantId, long customerId, String reason, Instant revokedAt) {
        jdbcTemplate.update("""
                        UPDATE zr_device_session
                        SET revoked = TRUE,
                            revoked_reason = ?,
                            revoked_at = ?
                        WHERE tenant_id = ? AND customer_id = ? AND revoked = FALSE
                        """,
                reason == null ? "ALL_DEVICES_REVOKED" : reason,
                toUtcOffset(revokedAt),
                tenantId,
                customerId
        );
    }
}
