package top.egon.cola.tianshi.zongren.infrastructure.persistence;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScopeContext;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScopeSqlHelper;
import top.egon.cola.tianshi.zongren.common.ZongrenPageData;
import top.egon.cola.tianshi.zongren.domain.gateway.CustomerGateway;
import top.egon.cola.tianshi.zongren.domain.model.Customer;
import top.egon.cola.tianshi.zongren.domain.model.CustomerIdentity;
import top.egon.cola.tianshi.zongren.domain.model.CustomerQueryFilter;
import top.egon.cola.tianshi.zongren.domain.model.OverviewStats;

import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static top.egon.cola.tianshi.zongren.infrastructure.persistence.JdbcTimestampHelper.readInstant;
import static top.egon.cola.tianshi.zongren.infrastructure.persistence.JdbcTimestampHelper.toUtcOffset;

@Repository
@RequiredArgsConstructor
public class JdbcCustomerGateway implements CustomerGateway {

    private static final RowMapper<Customer> CUSTOMER_MAPPER = (rs, rowNum) -> Customer.builder()
            .id(rs.getLong("id"))
            .tenantId(rs.getLong("tenant_id"))
            .customerNo(rs.getString("customer_no"))
            .email(rs.getString("email"))
            .phoneE164(rs.getString("phone_e164"))
            .phoneVerified(rs.getBoolean("phone_verified"))
            .passwordHash(rs.getString("password_hash"))
            .nickname(rs.getString("nickname"))
            .avatarUrl(rs.getString("avatar_url"))
            .locale(rs.getString("locale"))
            .eduVerified(rs.getBoolean("edu_verified"))
            .eduDomain(rs.getString("edu_domain"))
            .registerAppCode(rs.getString("register_app_code"))
            .registerSource(rs.getString("register_source"))
            .status(rs.getString("status"))
            .lastLoginAt(readInstant(rs, "last_login_at"))
            .createdAt(readInstant(rs, "created_at"))
            .updatedAt(readInstant(rs, "updated_at"))
            .build();

    private static final RowMapper<CustomerIdentity> IDENTITY_MAPPER = (rs, rowNum) -> CustomerIdentity.builder()
            .id(rs.getLong("id"))
            .tenantId(rs.getLong("tenant_id"))
            .customerId(rs.getLong("customer_id"))
            .identityType(rs.getString("identity_type"))
            .identifier(rs.getString("identifier"))
            .verified(rs.getBoolean("verified"))
            .verifiedAt(readInstant(rs, "verified_at"))
            .createdAt(readInstant(rs, "created_at"))
            .build();

    private final JdbcTemplate jdbcTemplate;

    @Override
    public Optional<Customer> findByEmail(long tenantId, String normalizedEmail) {
        if (normalizedEmail == null || normalizedEmail.isBlank()) {
            return Optional.empty();
        }
        List<Customer> list = jdbcTemplate.query(
                "SELECT * FROM zr_customer WHERE tenant_id = ? AND email = ?",
                CUSTOMER_MAPPER,
                tenantId,
                normalizedEmail.trim().toLowerCase(Locale.ROOT)
        );
        return list.stream().findFirst();
    }

    @Override
    public Optional<Customer> findByPhone(long tenantId, String phoneE164) {
        if (phoneE164 == null || phoneE164.isBlank()) {
            return Optional.empty();
        }
        List<Customer> list = jdbcTemplate.query(
                "SELECT * FROM zr_customer WHERE tenant_id = ? AND phone_e164 = ?",
                CUSTOMER_MAPPER,
                tenantId,
                phoneE164.trim()
        );
        return list.stream().findFirst();
    }

    private record ScopeOwner(Long orgId, Long deptId, String createUserId) {
    }

    @Override
    public Optional<Customer> findById(long tenantId, long customerId) {
        List<Customer> list = jdbcTemplate.query(
                "SELECT * FROM zr_customer WHERE tenant_id = ? AND id = ?",
                CUSTOMER_MAPPER,
                tenantId,
                customerId
        );
        if (list.isEmpty()) {
            return Optional.empty();
        }
        if (TianquanDataScopeContext.currentQueryScope() != null) {
            ScopeOwner owner = loadScopeOwner(tenantId, customerId);
            if (owner != null) {
                TianquanDataScopeContext.assertReadAllowed(owner.orgId(), owner.deptId(), null, owner.createUserId());
            }
        }
        return Optional.of(list.getFirst());
    }

    @Override
    public List<Customer> findByIds(long tenantId, Collection<Long> customerIds) {
        if (customerIds == null || customerIds.isEmpty()) {
            return List.of();
        }
        List<Long> validIds = customerIds.stream()
                .filter(id -> id != null && id > 0L)
                .collect(Collectors.toCollection(LinkedHashSet::new))
                .stream()
                .toList();
        if (validIds.isEmpty()) {
            return List.of();
        }
        String placeholders = validIds.stream().map(ignored -> "?").collect(Collectors.joining(", "));
        List<Object> params = new ArrayList<>(validIds.size() + 1);
        params.add(tenantId);
        params.addAll(validIds);
        return jdbcTemplate.query(
                "SELECT * FROM zr_customer WHERE tenant_id = ? AND id IN (" + placeholders + ") ORDER BY id ASC",
                CUSTOMER_MAPPER,
                params.toArray()
        );
    }

    @Override
    public Customer create(Customer customer) {
        Instant now = customer.getCreatedAt() != null ? customer.getCreatedAt() : Instant.now();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        String sql = """
                INSERT INTO zr_customer (
                    tenant_id, customer_no, email, phone_e164, phone_verified, password_hash, nickname, avatar_url,
                    locale, edu_verified, edu_domain, register_app_code, register_source,
                    status, last_login_at, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, new String[]{"id"});
            ps.setLong(1, customer.getTenantId());
            ps.setString(2, customer.getCustomerNo());
            ps.setString(3, blankToNull(customer.getEmail()));
            ps.setString(4, blankToNull(customer.getPhoneE164()));
            ps.setBoolean(5, customer.isPhoneVerified());
            ps.setString(6, customer.getPasswordHash() == null ? "" : customer.getPasswordHash());
            ps.setString(7, customer.getNickname());
            ps.setString(8, customer.getAvatarUrl() == null ? "" : customer.getAvatarUrl());
            ps.setString(9, customer.getLocale() == null ? "zh-CN" : customer.getLocale());
            ps.setBoolean(10, customer.isEduVerified());
            ps.setString(11, customer.getEduDomain() == null ? "" : customer.getEduDomain());
            ps.setString(12, customer.getRegisterAppCode() == null ? "smart-reader" : customer.getRegisterAppCode());
            ps.setString(13, customer.getRegisterSource() == null ? "EMAIL_OTP" : customer.getRegisterSource());
            ps.setString(14, customer.getStatus() == null ? "ACTIVE" : customer.getStatus());
            ps.setObject(15, toUtcOffset(customer.getLastLoginAt()));
            ps.setObject(16, toUtcOffset(now));
            ps.setObject(17, toUtcOffset(now));
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("Failed to retrieve generated id for zr_customer");
        }
        return findById(customer.getTenantId(), key.longValue()).orElseThrow();
    }

    @Override
    public Customer updateProfile(
            long tenantId,
            long customerId,
            String nickname,
            String avatarUrl,
            String locale,
            String passwordHash,
            Instant now
    ) {
        jdbcTemplate.update("""
                        UPDATE zr_customer
                        SET nickname = ?,
                            avatar_url = ?,
                            locale = ?,
                            password_hash = ?,
                            updated_at = ?
                        WHERE tenant_id = ? AND id = ?
                        """,
                nickname,
                avatarUrl == null ? "" : avatarUrl,
                locale == null ? "zh-CN" : locale,
                passwordHash == null ? "" : passwordHash,
                toUtcOffset(now),
                tenantId,
                customerId
        );
        return findById(tenantId, customerId).orElseThrow();
    }

    @Override
    public void updatePasswordHash(long tenantId, long customerId, String passwordHash, Instant now) {
        jdbcTemplate.update("""
                        UPDATE zr_customer
                        SET password_hash = ?,
                            updated_at = ?
                        WHERE tenant_id = ? AND id = ?
                        """,
                passwordHash == null ? "" : passwordHash,
                toUtcOffset(now),
                tenantId,
                customerId
        );
    }

    @Override
    public Customer updatePhone(long tenantId, long customerId, String phoneE164, boolean phoneVerified, Instant now) {
        jdbcTemplate.update("""
                        UPDATE zr_customer
                        SET phone_e164 = ?,
                            phone_verified = ?,
                            updated_at = ?
                        WHERE tenant_id = ? AND id = ?
                        """,
                blankToNull(phoneE164),
                phoneVerified,
                toUtcOffset(now),
                tenantId,
                customerId
        );
        return findById(tenantId, customerId).orElseThrow();
    }

    @Override
    public Customer updateEmailAndEdu(
            long tenantId,
            long customerId,
            String email,
            boolean eduVerified,
            String eduDomain,
            Instant now
    ) {
        jdbcTemplate.update("""
                        UPDATE zr_customer
                        SET email = ?,
                            edu_verified = ?,
                            edu_domain = ?,
                            updated_at = ?
                        WHERE tenant_id = ? AND id = ?
                        """,
                blankToNull(email),
                eduVerified,
                eduDomain == null ? "" : eduDomain,
                toUtcOffset(now),
                tenantId,
                customerId
        );
        return findById(tenantId, customerId).orElseThrow();
    }

    @Override
    public void updateLoginAndEdu(long tenantId, long customerId, boolean eduVerified, String eduDomain, Instant loginAt) {
        jdbcTemplate.update("""
                        UPDATE zr_customer
                        SET edu_verified = ?,
                            edu_domain = ?,
                            last_login_at = ?,
                            updated_at = ?
                        WHERE tenant_id = ? AND id = ?
                        """,
                eduVerified,
                eduDomain == null ? "" : eduDomain,
                toUtcOffset(loginAt),
                toUtcOffset(loginAt),
                tenantId,
                customerId
        );
    }

    @Override
    public Customer updateStatus(long tenantId, long customerId, String status, Instant now) {
        ScopeOwner owner = loadScopeOwner(tenantId, customerId);
        if (owner != null) {
            TianquanDataScopeContext.assertWriteAllowed(owner.orgId(), owner.deptId(), null, owner.createUserId());
        }
        jdbcTemplate.update("""
                        UPDATE zr_customer
                        SET status = ?,
                            updated_at = ?
                        WHERE tenant_id = ? AND id = ?
                        """,
                status,
                toUtcOffset(now),
                tenantId,
                customerId
        );
        return findById(tenantId, customerId).orElseThrow();
    }

    @Override
    public void upsertIdentity(CustomerIdentity identity) {
        Instant now = identity.getCreatedAt() != null ? identity.getCreatedAt() : Instant.now();
        List<Long> existing = jdbcTemplate.query(
                "SELECT id FROM zr_customer_identity WHERE tenant_id = ? AND identity_type = ? AND identifier = ?",
                (rs, rowNum) -> rs.getLong("id"),
                identity.getTenantId(),
                identity.getIdentityType(),
                identity.getIdentifier()
        );
        if (!existing.isEmpty()) {
            jdbcTemplate.update("""
                            UPDATE zr_customer_identity
                            SET customer_id = ?,
                                verified = ?,
                                verified_at = ?
                            WHERE id = ?
                            """,
                    identity.getCustomerId(),
                    identity.isVerified(),
                    toUtcOffset(identity.getVerifiedAt()),
                    existing.get(0)
            );
            return;
        }
        jdbcTemplate.update("""
                        INSERT INTO zr_customer_identity (
                            tenant_id, customer_id, identity_type, identifier, verified, verified_at, created_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                identity.getTenantId(),
                identity.getCustomerId(),
                identity.getIdentityType(),
                identity.getIdentifier(),
                identity.isVerified(),
                toUtcOffset(identity.getVerifiedAt()),
                toUtcOffset(now)
        );
    }

    @Override
    public List<CustomerIdentity> listIdentities(long tenantId, long customerId) {
        return jdbcTemplate.query(
                "SELECT * FROM zr_customer_identity WHERE tenant_id = ? AND customer_id = ? ORDER BY id ASC",
                IDENTITY_MAPPER,
                tenantId,
                customerId
        );
    }

    @Override
    public ZongrenPageData<Customer> queryPage(CustomerQueryFilter filter) {
        int pageNo = Math.max(1, filter.pageNo());
        int pageSize = Math.min(200, Math.max(1, filter.pageSize()));

        StringBuilder where = new StringBuilder(" WHERE tenant_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(filter.tenantId());

        if (filter.keyword() != null && !filter.keyword().isBlank()) {
            String pattern = "%" + filter.keyword().trim().toLowerCase(Locale.ROOT) + "%";
            where.append(" AND (COALESCE(LOWER(email), '') LIKE ? OR COALESCE(LOWER(phone_e164), '') LIKE ? OR LOWER(nickname) LIKE ? OR LOWER(customer_no) LIKE ?)");
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (filter.status() != null && !filter.status().isBlank()) {
            where.append(" AND status = ?");
            params.add(filter.status().trim().toUpperCase(Locale.ROOT));
        }
        if (filter.eduVerified() != null) {
            where.append(" AND edu_verified = ?");
            params.add(filter.eduVerified());
        }
        if (filter.appCode() != null && !filter.appCode().isBlank()) {
            where.append(" AND register_app_code = ?");
            params.add(filter.appCode().trim().toLowerCase(Locale.ROOT));
        }
        TianquanDataScopeSqlHelper.appendReadPredicate(
                where, params, TianquanDataScopeSqlHelper.SqlColumns.standard(null)
        );

        Long total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM zr_customer" + where,
                Long.class,
                params.toArray()
        );
        long effTotal = total == null ? 0L : total;
        if (effTotal == 0L) {
            return new ZongrenPageData<>(List.of(), 0L, pageNo, pageSize);
        }

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(pageSize);
        pageParams.add((pageNo - 1) * pageSize);

        List<Customer> records = jdbcTemplate.query(
                "SELECT * FROM zr_customer" + where + " ORDER BY id DESC LIMIT ? OFFSET ?",
                CUSTOMER_MAPPER,
                pageParams.toArray()
        );
        return new ZongrenPageData<>(records, effTotal, pageNo, pageSize);
    }

    @Override
    public OverviewStats queryOverviewStats(long tenantId, Instant todayStartUtc, Instant now, int windowDays) {
        int safeWindowDays = Math.min(90, Math.max(7, windowDays));
        LocalDate todayUtc = LocalDate.ofInstant(todayStartUtc, ZoneOffset.UTC);
        LocalDate startDateUtc = todayUtc.minusDays(safeWindowDays - 1L);
        Instant windowStartUtc = startDateUtc.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant sevenDaysAgoUtc = now.minus(7, ChronoUnit.DAYS);

        long total = count("SELECT COUNT(*) FROM zr_customer WHERE tenant_id = ?", tenantId);
        long active = count("SELECT COUNT(*) FROM zr_customer WHERE tenant_id = ? AND status = 'ACTIVE'", tenantId);
        long suspended = count("SELECT COUNT(*) FROM zr_customer WHERE tenant_id = ? AND status = 'SUSPENDED'", tenantId);
        long edu = count("SELECT COUNT(*) FROM zr_customer WHERE tenant_id = ? AND edu_verified = TRUE", tenantId);
        long passwordConfigured = count(
                "SELECT COUNT(*) FROM zr_customer WHERE tenant_id = ? AND password_hash <> ''",
                tenantId
        );
        long todayNew = count(
                "SELECT COUNT(*) FROM zr_customer WHERE tenant_id = ? AND created_at >= ?",
                tenantId,
                toUtcOffset(todayStartUtc)
        );
        long active7d = count(
                "SELECT COUNT(*) FROM zr_customer WHERE tenant_id = ? AND last_login_at >= ?",
                tenantId,
                toUtcOffset(sevenDaysAgoUtc)
        );
        long onlineSessions = count(
                "SELECT COUNT(*) FROM zr_device_session WHERE tenant_id = ? AND revoked = FALSE AND expires_at > ?",
                tenantId,
                toUtcOffset(now)
        );
        long activeApps = count(
                "SELECT COUNT(*) FROM zr_client_app WHERE tenant_id = ? AND status = 'ACTIVE'",
                tenantId
        );

        List<OverviewStats.DailyTrendPoint> dailyTrends = queryDailyTrends(
                tenantId, startDateUtc, todayUtc, windowStartUtc
        );
        List<OverviewStats.AppMetricPoint> appBreakdown = queryAppBreakdown(tenantId, now);
        List<OverviewStats.NamedMetricCount> channelBreakdown = queryNamedCounts(
                "SELECT COALESCE(NULLIF(LOWER(TRIM(channel)), ''), 'unknown') AS code, COUNT(*) AS cnt " +
                        "FROM zr_device_session WHERE tenant_id = ? AND revoked = FALSE AND expires_at > ?",
                " GROUP BY COALESCE(NULLIF(LOWER(TRIM(channel)), ''), 'unknown') ORDER BY cnt DESC, code ASC",
                tenantId,
                toUtcOffset(now)
        );
        List<OverviewStats.NamedMetricCount> platformBreakdown = queryNamedCounts(
                "SELECT COALESCE(NULLIF(TRIM(platform), ''), 'Unknown') AS code, COUNT(*) AS cnt " +
                        "FROM zr_device_session WHERE tenant_id = ? AND revoked = FALSE AND expires_at > ?",
                " GROUP BY COALESCE(NULLIF(TRIM(platform), ''), 'Unknown') ORDER BY cnt DESC, code ASC LIMIT 10",
                tenantId,
                toUtcOffset(now)
        );
        List<OverviewStats.NamedMetricCount> registerSourceBreakdown = queryNamedCounts(
                "SELECT COALESCE(NULLIF(UPPER(TRIM(register_source)), ''), 'UNKNOWN') AS code, COUNT(*) AS cnt " +
                        "FROM zr_customer WHERE tenant_id = ?",
                " GROUP BY COALESCE(NULLIF(UPPER(TRIM(register_source)), ''), 'UNKNOWN') ORDER BY cnt DESC, code ASC",
                tenantId
        );
        List<OverviewStats.NamedMetricCount> topEduDomains = queryNamedCounts(
                "SELECT LOWER(TRIM(edu_domain)) AS code, COUNT(*) AS cnt " +
                        "FROM zr_customer WHERE tenant_id = ? AND edu_verified = TRUE AND TRIM(edu_domain) <> ''",
                " GROUP BY LOWER(TRIM(edu_domain)) ORDER BY cnt DESC, code ASC LIMIT 8",
                tenantId
        );

        return new OverviewStats(
                total,
                active,
                suspended,
                edu,
                passwordConfigured,
                todayNew,
                active7d,
                onlineSessions,
                activeApps,
                safeWindowDays,
                dailyTrends,
                appBreakdown,
                channelBreakdown,
                platformBreakdown,
                registerSourceBreakdown,
                topEduDomains
        );
    }

    private List<OverviewStats.DailyTrendPoint> queryDailyTrends(
            long tenantId,
            LocalDate startDateUtc,
            LocalDate todayUtc,
            Instant windowStartUtc
    ) {
        Map<LocalDate, long[]> signupMap = new HashMap<>();
        StringBuilder signupSql = new StringBuilder(
                "SELECT CAST(created_at AT TIME ZONE 'UTC' AS DATE) AS stat_date, " +
                        "COUNT(*) AS total_cnt, " +
                        "SUM(CASE WHEN edu_verified = TRUE THEN 1 ELSE 0 END) AS edu_cnt " +
                        "FROM zr_customer WHERE tenant_id = ? AND created_at >= ?"
        );
        List<Object> signupParams = new ArrayList<>();
        signupParams.add(tenantId);
        signupParams.add(toUtcOffset(windowStartUtc));
        TianquanDataScopeSqlHelper.appendReadPredicate(
                signupSql, signupParams, TianquanDataScopeSqlHelper.SqlColumns.standard(null)
        );
        signupSql.append(" GROUP BY CAST(created_at AT TIME ZONE 'UTC' AS DATE)");
        jdbcTemplate.query(signupSql.toString(), rs -> {
            LocalDate date = rs.getObject("stat_date", LocalDate.class);
            if (date != null) {
                signupMap.put(date, new long[]{rs.getLong("total_cnt"), rs.getLong("edu_cnt")});
            }
        }, signupParams.toArray());

        Map<LocalDate, Long> activeUserMap = new HashMap<>();
        StringBuilder loginSql = new StringBuilder(
                "SELECT CAST(login_at AT TIME ZONE 'UTC' AS DATE) AS stat_date, " +
                        "COUNT(DISTINCT customer_id) AS active_users " +
                        "FROM zr_device_session WHERE tenant_id = ? AND login_at >= ?"
        );
        List<Object> loginParams = new ArrayList<>();
        loginParams.add(tenantId);
        loginParams.add(toUtcOffset(windowStartUtc));
        TianquanDataScopeSqlHelper.appendReadPredicate(
                loginSql, loginParams, TianquanDataScopeSqlHelper.SqlColumns.standard(null)
        );
        loginSql.append(" GROUP BY CAST(login_at AT TIME ZONE 'UTC' AS DATE)");
        jdbcTemplate.query(loginSql.toString(), rs -> {
            LocalDate date = rs.getObject("stat_date", LocalDate.class);
            if (date != null) {
                activeUserMap.put(date, rs.getLong("active_users"));
            }
        }, loginParams.toArray());

        List<OverviewStats.DailyTrendPoint> points = new ArrayList<>();
        for (LocalDate d = startDateUtc; !d.isAfter(todayUtc); d = d.plusDays(1)) {
            long[] signups = signupMap.getOrDefault(d, new long[]{0L, 0L});
            long activeUsers = activeUserMap.getOrDefault(d, 0L);
            points.add(new OverviewStats.DailyTrendPoint(d.toString(), signups[0], signups[1], activeUsers));
        }
        return points;
    }

    private List<OverviewStats.AppMetricPoint> queryAppBreakdown(long tenantId, Instant now) {
        Map<String, long[]> byApp = new LinkedHashMap<>();

        StringBuilder customerSql = new StringBuilder(
                "SELECT COALESCE(NULLIF(LOWER(TRIM(register_app_code)), ''), 'unknown') AS code, " +
                        "COUNT(*) AS total_cnt, " +
                        "SUM(CASE WHEN edu_verified = TRUE THEN 1 ELSE 0 END) AS edu_cnt " +
                        "FROM zr_customer WHERE tenant_id = ?"
        );
        List<Object> customerParams = new ArrayList<>();
        customerParams.add(tenantId);
        TianquanDataScopeSqlHelper.appendReadPredicate(
                customerSql, customerParams, TianquanDataScopeSqlHelper.SqlColumns.standard(null)
        );
        customerSql.append(" GROUP BY COALESCE(NULLIF(LOWER(TRIM(register_app_code)), ''), 'unknown')");
        jdbcTemplate.query(customerSql.toString(), rs -> {
            String code = rs.getString("code");
            byApp.computeIfAbsent(code, k -> new long[3]);
            long[] vals = byApp.get(code);
            vals[0] = rs.getLong("total_cnt");
            vals[1] = rs.getLong("edu_cnt");
        }, customerParams.toArray());

        StringBuilder sessionSql = new StringBuilder(
                "SELECT COALESCE(NULLIF(LOWER(TRIM(app_code)), ''), 'unknown') AS code, COUNT(*) AS online_cnt " +
                        "FROM zr_device_session WHERE tenant_id = ? AND revoked = FALSE AND expires_at > ?"
        );
        List<Object> sessionParams = new ArrayList<>();
        sessionParams.add(tenantId);
        sessionParams.add(toUtcOffset(now));
        TianquanDataScopeSqlHelper.appendReadPredicate(
                sessionSql, sessionParams, TianquanDataScopeSqlHelper.SqlColumns.standard(null)
        );
        sessionSql.append(" GROUP BY COALESCE(NULLIF(LOWER(TRIM(app_code)), ''), 'unknown')");
        jdbcTemplate.query(sessionSql.toString(), rs -> {
            String code = rs.getString("code");
            byApp.computeIfAbsent(code, k -> new long[3]);
            byApp.get(code)[2] = rs.getLong("online_cnt");
        }, sessionParams.toArray());

        return byApp.entrySet().stream()
                .map(e -> new OverviewStats.AppMetricPoint(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2]))
                .sorted(Comparator.comparingLong((OverviewStats.AppMetricPoint p) ->
                                p.totalCustomers() + p.onlineSessions()).reversed()
                        .thenComparing(OverviewStats.AppMetricPoint::appCode))
                .toList();
    }

    private List<OverviewStats.NamedMetricCount> queryNamedCounts(String baseSql, String groupOrderSuffix, Object... args) {
        StringBuilder sb = new StringBuilder(baseSql);
        List<Object> params = new ArrayList<>(List.of(args));
        TianquanDataScopeSqlHelper.appendReadPredicate(
                sb, params, TianquanDataScopeSqlHelper.SqlColumns.standard(null)
        );
        sb.append(groupOrderSuffix);
        return jdbcTemplate.query(
                sb.toString(),
                (rs, rowNum) -> new OverviewStats.NamedMetricCount(rs.getString("code"), rs.getLong("cnt")),
                params.toArray()
        );
    }

    private long count(String sql, Object... args) {
        StringBuilder sb = new StringBuilder(sql);
        List<Object> params = new ArrayList<>(List.of(args));
        TianquanDataScopeSqlHelper.appendReadPredicate(
                sb, params, TianquanDataScopeSqlHelper.SqlColumns.standard(null)
        );
        Long val = jdbcTemplate.queryForObject(sb.toString(), Long.class, params.toArray());
        return val == null ? 0L : val;
    }

    private ScopeOwner loadScopeOwner(long tenantId, long customerId) {
        List<ScopeOwner> rows = jdbcTemplate.query(
                "SELECT org_id, dept_id, create_user_id FROM zr_customer WHERE tenant_id = ? AND id = ?",
                (rs, rowNum) -> new ScopeOwner(rs.getLong("org_id"), rs.getLong("dept_id"), rs.getString("create_user_id")),
                tenantId,
                customerId
        );
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
