package top.egon.cola.tianshi.zongren.application;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import top.egon.cola.platform.tianquan.auth.starter.TianquanCustomerClaimsVO;
import top.egon.cola.platform.tianquan.auth.starter.TianquanCustomerSessionRecordVO;
import top.egon.cola.platform.tianquan.auth.starter.TianquanJwtVerificationException;
import top.egon.cola.platform.tianquan.auth.starter.TianquanJwtVerifier;
import top.egon.cola.platform.tianquan.auth.starter.TianquanSessionStore;
import top.egon.cola.platform.tianquan.auth.starter.TianquanVerifiedJwtVO;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.common.ZongrenPageData;
import top.egon.cola.tianshi.zongren.domain.gateway.ClientAppGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.CustomerGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.DeviceSessionGateway;
import top.egon.cola.tianshi.zongren.domain.model.ClientApp;
import top.egon.cola.tianshi.zongren.domain.model.Customer;
import top.egon.cola.tianshi.zongren.domain.model.CustomerQueryFilter;
import top.egon.cola.tianshi.zongren.domain.model.DeviceSession;
import top.egon.cola.tianshi.zongren.domain.model.OverviewStats;
import top.egon.cola.tianshi.zongren.facade.dto.AdminCustomerDetailView;
import top.egon.cola.tianshi.zongren.facade.dto.AdminOverviewView;
import top.egon.cola.tianshi.zongren.facade.dto.AdminSessionView;
import top.egon.cola.tianshi.zongren.facade.dto.ClientAppView;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerDeviceView;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerProfileView;
import top.egon.cola.tianshi.zongren.facade.dto.InternalCustomerSummaryView;
import top.egon.cola.tianshi.zongren.facade.dto.SaveClientAppRequest;
import top.egon.cola.tianshi.zongren.facade.dto.TokenIntrospectView;
import top.egon.cola.tianshi.zongren.facade.dto.UpdateCustomerStatusRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ZongrenAdminApplicationService {

    private static final int DEFAULT_OVERVIEW_DAYS = 14;
    private static final int MIN_OVERVIEW_DAYS = 7;
    private static final int MAX_OVERVIEW_DAYS = 90;
    private static final int MAX_BATCH_QUERY_IDS = 200;

    private final CustomerGateway customerGateway;
    private final ClientAppGateway clientAppGateway;
    private final DeviceSessionGateway deviceSessionGateway;
    private final TianquanSessionStore tianquanSessionStore;
    private final TianquanJwtVerifier tianquanJwtVerifier;
    private final Clock clock;

    public AdminOverviewView getOverview(long tenantId, Integer requestedDays) {
        int windowDays = requestedDays == null
                ? DEFAULT_OVERVIEW_DAYS
                : Math.min(MAX_OVERVIEW_DAYS, Math.max(MIN_OVERVIEW_DAYS, requestedDays));
        Instant now = clock.instant();
        Instant todayStartUtc = LocalDate.ofInstant(now, ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC);
        OverviewStats stats = customerGateway.queryOverviewStats(tenantId, todayStartUtc, now, windowDays);

        Map<String, ClientApp> appsByCode = new LinkedHashMap<>();
        for (ClientApp app : clientAppGateway.listByTenant(tenantId)) {
            if (app.getAppCode() != null && !app.getAppCode().isBlank()) {
                appsByCode.putIfAbsent(app.getAppCode().trim().toLowerCase(Locale.ROOT), app);
            }
        }

        Map<String, OverviewStats.AppMetricPoint> metricsByCode = new LinkedHashMap<>();
        for (OverviewStats.AppMetricPoint metric : stats.appBreakdown()) {
            metricsByCode.put(metric.appCode(), metric);
        }
        for (ClientApp app : appsByCode.values()) {
            String code = app.getAppCode().trim().toLowerCase(Locale.ROOT);
            if ("ACTIVE".equalsIgnoreCase(app.getStatus())) {
                metricsByCode.putIfAbsent(code, new OverviewStats.AppMetricPoint(code, 0L, 0L, 0L));
            }
        }

        List<AdminOverviewView.AppOverviewItem> appItems = metricsByCode.values().stream()
                .map(metric -> {
                    ClientApp app = appsByCode.get(metric.appCode());
                    String nameZh = app != null && app.getAppNameZh() != null && !app.getAppNameZh().isBlank()
                            ? app.getAppNameZh()
                            : metric.appCode();
                    String nameEn = app != null && app.getAppNameEn() != null && !app.getAppNameEn().isBlank()
                            ? app.getAppNameEn()
                            : nameZh;
                    return new AdminOverviewView.AppOverviewItem(
                            metric.appCode(),
                            nameZh,
                            nameEn,
                            metric.totalCustomers(),
                            metric.eduCustomers(),
                            metric.onlineSessions()
                    );
                })
                .sorted(Comparator.comparingLong((AdminOverviewView.AppOverviewItem item) ->
                                item.totalCustomers() + item.onlineSessions()).reversed()
                        .thenComparing(AdminOverviewView.AppOverviewItem::appCode))
                .toList();

        return new AdminOverviewView(
                stats.totalCustomers(),
                stats.activeCustomers(),
                stats.suspendedCustomers(),
                stats.eduVerifiedCustomers(),
                stats.passwordConfiguredCustomers(),
                stats.todayNewCustomers(),
                stats.active7dCustomers(),
                stats.onlineDeviceSessions(),
                stats.activeClientApps(),
                stats.windowDays(),
                stats.dailyTrends().stream()
                        .map(p -> new AdminOverviewView.DailyTrendItem(
                                p.date(), p.newCustomers(), p.newEduCustomers(), p.activeUsers()))
                        .toList(),
                appItems,
                stats.channelBreakdown().stream()
                        .map(m -> new AdminOverviewView.MetricCountItem(m.code(), m.count()))
                        .toList(),
                stats.platformBreakdown().stream()
                        .map(m -> new AdminOverviewView.MetricCountItem(m.code(), m.count()))
                        .toList(),
                stats.registerSourceBreakdown().stream()
                        .map(m -> new AdminOverviewView.MetricCountItem(m.code(), m.count()))
                        .toList(),
                stats.topEduDomains().stream()
                        .map(m -> new AdminOverviewView.MetricCountItem(m.code(), m.count()))
                        .toList()
        );
    }

    public ZongrenPageData<CustomerProfileView> queryCustomers(
            long tenantId,
            String keyword,
            String status,
            Boolean eduVerified,
            String appCode,
            int pageNo,
            int pageSize
    ) {
        ZongrenPageData<Customer> page = customerGateway.queryPage(new CustomerQueryFilter(
                tenantId, keyword, status, eduVerified, appCode, pageNo, pageSize
        ));
        List<CustomerProfileView> views = page.records().stream()
                .map(ZongrenViewAssembler::toProfileView)
                .toList();
        return new ZongrenPageData<>(views, page.total(), page.pageNo(), page.pageSize());
    }

    public AdminCustomerDetailView getCustomerDetail(long tenantId, long customerId) {
        Customer customer = customerGateway.findById(tenantId, customerId)
                .orElseThrow(() -> new ZongrenBizException(404, "err.customer_not_found"));
        Instant now = clock.instant();
        Map<String, TianquanCustomerSessionRecordVO> activeSlots =
                tianquanSessionStore.listCustomerDeviceSessions(tenantId, customerId);
        var identities = customerGateway.listIdentities(tenantId, customerId).stream()
                .map(ZongrenViewAssembler::toIdentityView)
                .toList();

        List<DeviceSession> dbSessions = deviceSessionGateway.listByCustomer(tenantId, customerId);
        Map<String, DeviceSession> dbBySid = new LinkedHashMap<>();
        for (DeviceSession db : dbSessions) {
            if (db.getSessionId() != null && !db.getSessionId().isBlank()) {
                dbBySid.putIfAbsent(db.getSessionId(), db);
            }
        }

        List<CustomerDeviceView> devices = new ArrayList<>();
        Set<String> seenSessionIds = new HashSet<>();
        for (TianquanCustomerSessionRecordVO rec : activeSlots.values()) {
            devices.add(ZongrenViewAssembler.toDeviceViewFromActiveRecord(rec, dbBySid.get(rec.sid()), null, now));
            seenSessionIds.add(rec.sid());
        }
        for (DeviceSession db : dbSessions) {
            if (!seenSessionIds.contains(db.getSessionId())) {
                devices.add(ZongrenViewAssembler.toDeviceViewFromDbSession(db, activeSlots, null, now));
            }
        }

        return new AdminCustomerDetailView(
                ZongrenViewAssembler.toProfileView(customer),
                identities,
                devices
        );
    }

    public CustomerProfileView updateCustomerStatus(long tenantId, long customerId, UpdateCustomerStatusRequest request) {
        if (request == null || request.status() == null || request.status().isBlank()) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        String normalizedStatus = request.status().trim().toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(normalizedStatus)
                && !"FROZEN".equals(normalizedStatus)
                && !"SUSPENDED".equals(normalizedStatus)) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        customerGateway.findById(tenantId, customerId)
                .orElseThrow(() -> new ZongrenBizException(404, "err.customer_not_found"));

        Instant now = clock.instant();
        Customer updated = customerGateway.updateStatus(tenantId, customerId, normalizedStatus, now);

        if (!"ACTIVE".equals(normalizedStatus)) {
            String reason = (request.reason() != null && !request.reason().isBlank())
                    ? "ADMIN_" + normalizedStatus + ":" + request.reason().trim()
                    : "ADMIN_" + normalizedStatus;
            tianquanSessionStore.revokeAllCustomerSessions(tenantId, customerId);
            deviceSessionGateway.revokeAllByCustomer(tenantId, customerId, reason, now);
        }
        return ZongrenViewAssembler.toProfileView(updated);
    }

    public List<ClientAppView> listClientApps(long tenantId) {
        return clientAppGateway.listByTenant(tenantId).stream()
                .map(ZongrenViewAssembler::toClientAppView)
                .toList();
    }

    public ClientAppView createClientApp(long tenantId, SaveClientAppRequest request) {
        validateClientAppRequest(request);
        String clientId = request.clientId().trim();
        if (clientAppGateway.findByClientId(clientId).isPresent()) {
            throw new ZongrenBizException(409, "err.client_exists");
        }
        Instant now = clock.instant();
        ClientApp created = clientAppGateway.create(ClientApp.builder()
                .tenantId(tenantId)
                .appCode(request.appCode().trim().toLowerCase(Locale.ROOT))
                .clientId(clientId)
                .appNameZh(request.appNameZh().trim())
                .appNameEn(request.appNameEn() != null && !request.appNameEn().isBlank()
                        ? request.appNameEn().trim()
                        : request.appNameZh().trim())
                .clientType(normalizeOrDefault(request.clientType(), "PUBLIC_PKCE").toUpperCase(Locale.ROOT))
                .redirectUris(normalizeOrDefault(request.redirectUris(), ""))
                .allowedChannels(normalizeOrDefault(request.allowedChannels(), "desktop,web,mobile"))
                .defaultMaxDevices(positiveOrDefault(request.defaultMaxDevices(), 2))
                .accessTtlSec(positiveOrDefault(request.accessTtlSec(), 1800))
                .refreshTtlSec(positiveOrDefault(request.refreshTtlSec(), 2592000))
                .status(normalizeOrDefault(request.status(), "ACTIVE").toUpperCase(Locale.ROOT))
                .createdAt(now)
                .updatedAt(now)
                .build());
        return ZongrenViewAssembler.toClientAppView(created);
    }

    public ClientAppView updateClientApp(long tenantId, long id, SaveClientAppRequest request) {
        validateClientAppRequest(request);
        ClientApp existing = clientAppGateway.findById(id)
                .filter(a -> a.getTenantId() != null && a.getTenantId() == tenantId)
                .orElseThrow(() -> new ZongrenBizException(404, "err.client_not_found"));

        String clientId = request.clientId().trim();
        clientAppGateway.findByClientId(clientId).ifPresent(other -> {
            if (!other.getId().equals(existing.getId())) {
                throw new ZongrenBizException(409, "err.client_exists");
            }
        });

        existing.setAppCode(request.appCode().trim().toLowerCase(Locale.ROOT));
        existing.setClientId(clientId);
        existing.setAppNameZh(request.appNameZh().trim());
        existing.setAppNameEn(request.appNameEn() != null && !request.appNameEn().isBlank()
                ? request.appNameEn().trim()
                : request.appNameZh().trim());
        existing.setClientType(normalizeOrDefault(request.clientType(), existing.getClientType()).toUpperCase(Locale.ROOT));
        existing.setRedirectUris(request.redirectUris() != null ? request.redirectUris().trim() : existing.getRedirectUris());
        existing.setAllowedChannels(normalizeOrDefault(request.allowedChannels(), existing.getAllowedChannels()));
        existing.setDefaultMaxDevices(positiveOrDefault(request.defaultMaxDevices(), existing.getDefaultMaxDevices()));
        existing.setAccessTtlSec(positiveOrDefault(request.accessTtlSec(), existing.getAccessTtlSec()));
        existing.setRefreshTtlSec(positiveOrDefault(request.refreshTtlSec(), existing.getRefreshTtlSec()));
        existing.setStatus(normalizeOrDefault(request.status(), existing.getStatus()).toUpperCase(Locale.ROOT));
        existing.setUpdatedAt(clock.instant());

        return ZongrenViewAssembler.toClientAppView(clientAppGateway.update(existing));
    }

    public List<AdminSessionView> listSessions(long tenantId, String email, String appCode, boolean activeOnly) {
        Instant now = clock.instant();
        List<DeviceSession> rows = deviceSessionGateway.queryAdminSessions(tenantId, email, appCode, activeOnly, now);
        Map<Long, Map<String, TianquanCustomerSessionRecordVO>> slotCache = new HashMap<>();
        return rows.stream()
                .map(row -> {
                    Map<String, TianquanCustomerSessionRecordVO> slots = slotCache.computeIfAbsent(
                            row.getCustomerId(),
                            cid -> tianquanSessionStore.listCustomerDeviceSessions(tenantId, cid)
                    );
                    return ZongrenViewAssembler.toAdminSessionView(row, slots, now);
                })
                .filter(view -> !activeOnly || view.online())
                .toList();
    }

    public void revokeSession(long tenantId, String sessionId) {
        revokeSession(tenantId, sessionId, null);
    }

    public void revokeSession(long tenantId, String sessionId, Long optionalCustomerId) {
        if (sessionId == null || sessionId.isBlank()) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        String trimmedSid = sessionId.trim();
        Instant now = clock.instant();

        Optional<DeviceSession> dbSessionOpt = deviceSessionGateway.findBySessionId(trimmedSid)
                .filter(s -> s.getTenantId() != null && s.getTenantId() == tenantId);
        if (dbSessionOpt.isPresent()) {
            DeviceSession session = dbSessionOpt.get();
            deviceSessionGateway.revokeBySessionId(session.getSessionId(), "ADMIN_FORCE_REVOKED", now);
            tianquanSessionStore.revokeCustomerSessionById(tenantId, session.getCustomerId(), session.getSessionId());
            return;
        }

        if (optionalCustomerId != null && optionalCustomerId > 0L) {
            Customer customer = customerGateway.findById(tenantId, optionalCustomerId)
                    .orElseThrow(() -> new ZongrenBizException(404, "err.session_not_found"));
            if (!tianquanSessionStore.revokeCustomerSessionById(tenantId, customer.getId(), trimmedSid)) {
                throw new ZongrenBizException(404, "err.session_not_found");
            }
            return;
        }

        ZongrenPageData<Customer> page = customerGateway.queryPage(
                new CustomerQueryFilter(tenantId, null, null, null, null, 1, 500)
        );
        for (Customer customer : page.records()) {
            if (tianquanSessionStore.revokeCustomerSessionById(tenantId, customer.getId(), trimmedSid)) {
                return;
            }
        }
        throw new ZongrenBizException(404, "err.session_not_found");
    }

    public InternalCustomerSummaryView getInternalCustomerSummary(long tenantId, long customerId) {
        Customer customer = customerGateway.findById(tenantId, customerId)
                .orElseThrow(() -> new ZongrenBizException(404, "err.customer_not_found"));
        return ZongrenViewAssembler.toInternalSummary(customer);
    }

    public List<InternalCustomerSummaryView> batchGetInternalCustomerSummaries(long tenantId, List<Long> customerIds) {
        if (customerIds == null || customerIds.isEmpty()) {
            return List.of();
        }
        List<Long> validIds = customerIds.stream()
                .filter(id -> id != null && id > 0L)
                .distinct()
                .toList();
        if (validIds.size() > MAX_BATCH_QUERY_IDS) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        if (validIds.isEmpty()) {
            return List.of();
        }
        return customerGateway.findByIds(tenantId, validIds).stream()
                .map(ZongrenViewAssembler::toInternalSummary)
                .toList();
    }

    public TokenIntrospectView introspectCustomerToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return TokenIntrospectView.inactive("TOKEN_MISSING");
        }
        String trimmed = rawToken.trim();
        final TianquanVerifiedJwtVO verified;
        try {
            verified = tianquanJwtVerifier.verifyAccessTokenSignatureOnly(trimmed);
        } catch (TianquanJwtVerificationException ex) {
            return TokenIntrospectView.inactive("TOKEN_INVALID");
        }
        if (verified.kind() != TianquanVerifiedJwtVO.TokenKind.CUSTOMER_ACCESS || verified.customer() == null) {
            return TokenIntrospectView.inactive("NOT_CUSTOMER_TOKEN");
        }
        TianquanCustomerClaimsVO custClaims = verified.customer();
        long tenantId = verified.tenantId() != null && verified.tenantId() > 0L ? verified.tenantId() : 1L;
        long customerId = custClaims.customerId();
        String channel = TianquanCustomerSessionRecordVO.normalizeTocChannel(verified.channel());
        String deviceId = TianquanCustomerSessionRecordVO.normalizeDeviceId(custClaims.deviceId());
        Instant now = clock.instant();

        boolean slotActive = tianquanSessionStore.isCustomerAccessTokenActive(
                tenantId, customerId, channel, deviceId, verified.jti(), now.getEpochSecond()
        );
        if (!slotActive) {
            return TokenIntrospectView.inactive("SESSION_REVOKED");
        }

        Customer customer = customerGateway.findById(tenantId, customerId).orElse(null);
        if (customer == null) {
            return TokenIntrospectView.inactive("CUSTOMER_NOT_FOUND");
        }
        if (!customer.isActive()) {
            return TokenIntrospectView.inactive("CUSTOMER_SUSPENDED");
        }

        return new TokenIntrospectView(
                true,
                "OK",
                "c:" + customer.getId(),
                "CUSTOMER",
                "access",
                customer.getTenantId(),
                customer.getId(),
                customer.getEmail(),
                customer.getPhoneE164(),
                customer.getNickname(),
                customer.isEduVerified(),
                customer.getEduDomain(),
                customer.getStatus(),
                custClaims.appCode(),
                channel,
                deviceId,
                verified.sessionId(),
                verified.jti(),
                verified.expiresAt() != null ? verified.expiresAt().getEpochSecond() : null
        );
    }

    private static void validateClientAppRequest(SaveClientAppRequest req) {
        if (req == null
                || req.appCode() == null || req.appCode().isBlank()
                || req.clientId() == null || req.clientId().isBlank()
                || req.appNameZh() == null || req.appNameZh().isBlank()) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
    }

    private static String normalizeOrDefault(String val, String fallback) {
        return (val == null || val.isBlank()) ? fallback : val.trim();
    }

    private static int positiveOrDefault(Integer val, int fallback) {
        return (val != null && val > 0) ? val : fallback;
    }
}
