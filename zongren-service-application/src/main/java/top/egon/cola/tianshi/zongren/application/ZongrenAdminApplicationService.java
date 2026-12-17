package top.egon.cola.tianshi.zongren.application;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.common.ZongrenPageData;
import top.egon.cola.tianshi.zongren.domain.gateway.ClientAppGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.CustomerGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.CustomerJwtGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.DeviceSessionGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.MultiDeviceSessionStore;
import top.egon.cola.tianshi.zongren.domain.model.ActiveDeviceSlot;
import top.egon.cola.tianshi.zongren.domain.model.ClientApp;
import top.egon.cola.tianshi.zongren.domain.model.Customer;
import top.egon.cola.tianshi.zongren.domain.model.CustomerQueryFilter;
import top.egon.cola.tianshi.zongren.domain.model.DeviceSession;
import top.egon.cola.tianshi.zongren.domain.model.OverviewStats;
import top.egon.cola.tianshi.zongren.domain.model.VerifiedCustomerToken;
import top.egon.cola.tianshi.zongren.domain.policy.ChannelAndDevicePolicy;
import top.egon.cola.tianshi.zongren.facade.dto.AdminCustomerDetailView;
import top.egon.cola.tianshi.zongren.facade.dto.AdminOverviewView;
import top.egon.cola.tianshi.zongren.facade.dto.AdminSessionView;
import top.egon.cola.tianshi.zongren.facade.dto.ClientAppView;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerProfileView;
import top.egon.cola.tianshi.zongren.facade.dto.InternalCustomerSummaryView;
import top.egon.cola.tianshi.zongren.facade.dto.SaveClientAppRequest;
import top.egon.cola.tianshi.zongren.facade.dto.TokenIntrospectView;
import top.egon.cola.tianshi.zongren.facade.dto.UpdateCustomerStatusRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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
    private final MultiDeviceSessionStore multiDeviceSessionStore;
    private final CustomerJwtGateway customerJwtGateway;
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
        Map<String, ActiveDeviceSlot> activeSlots = multiDeviceSessionStore.listActiveSlots(
                tenantId, customerId, now.getEpochSecond()
        );
        var identities = customerGateway.listIdentities(tenantId, customerId).stream()
                .map(ZongrenViewAssembler::toIdentityView)
                .toList();
        var devices = deviceSessionGateway.listByCustomer(tenantId, customerId).stream()
                .map(s -> ZongrenViewAssembler.toDeviceView(s, activeSlots, null, now))
                .toList();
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
        if (!"ACTIVE".equals(normalizedStatus) && !"SUSPENDED".equals(normalizedStatus)) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        customerGateway.findById(tenantId, customerId)
                .orElseThrow(() -> new ZongrenBizException(404, "err.customer_not_found"));

        Instant now = clock.instant();
        Customer updated = customerGateway.updateStatus(tenantId, customerId, normalizedStatus, now);

        if ("SUSPENDED".equals(normalizedStatus)) {
            String reason = (request.reason() != null && !request.reason().isBlank())
                    ? "ADMIN_SUSPENDED:" + request.reason().trim()
                    : "ADMIN_SUSPENDED";
            multiDeviceSessionStore.removeAllSlots(tenantId, customerId);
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
        long nowSec = now.getEpochSecond();
        List<DeviceSession> rows = deviceSessionGateway.queryAdminSessions(tenantId, email, appCode, activeOnly, now);
        Map<Long, Map<String, ActiveDeviceSlot>> slotCache = new HashMap<>();
        return rows.stream()
                .map(row -> {
                    Map<String, ActiveDeviceSlot> slots = slotCache.computeIfAbsent(
                            row.getCustomerId(),
                            cid -> multiDeviceSessionStore.listActiveSlots(tenantId, cid, nowSec)
                    );
                    return ZongrenViewAssembler.toAdminSessionView(row, slots, now);
                })
                .filter(view -> !activeOnly || view.online())
                .toList();
    }

    public void revokeSession(long tenantId, String sessionId) {
        DeviceSession session = deviceSessionGateway.findBySessionId(sessionId)
                .filter(s -> s.getTenantId() != null && s.getTenantId() == tenantId)
                .orElseThrow(() -> new ZongrenBizException(404, "err.session_not_found"));

        Instant now = clock.instant();
        deviceSessionGateway.revokeBySessionId(session.getSessionId(), "ADMIN_FORCE_REVOKED", now);
        multiDeviceSessionStore.removeBySessionId(tenantId, session.getCustomerId(), session.getSessionId());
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
        if (!customerJwtGateway.isCustomerJwt(trimmed)) {
            return TokenIntrospectView.inactive("NOT_CUSTOMER_TOKEN");
        }
        Instant now = clock.instant();
        final VerifiedCustomerToken verified;
        try {
            verified = customerJwtGateway.verifyAccessToken(trimmed, now);
        } catch (ZongrenBizException ex) {
            return TokenIntrospectView.inactive("TOKEN_INVALID");
        }

        String channel = ChannelAndDevicePolicy.normalizeChannel(verified.channel());
        String deviceId = ChannelAndDevicePolicy.normalizeDeviceId(verified.deviceId());
        String slotField = ChannelAndDevicePolicy.buildSlotField(channel, deviceId);
        boolean slotActive = multiDeviceSessionStore.isAccessTokenActive(
                verified.tenantId(),
                verified.customerId(),
                slotField,
                verified.jti(),
                now.getEpochSecond()
        );
        if (!slotActive) {
            return TokenIntrospectView.inactive("SESSION_REVOKED");
        }

        Customer customer = customerGateway.findById(verified.tenantId(), verified.customerId()).orElse(null);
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
                verified.appCode(),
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
