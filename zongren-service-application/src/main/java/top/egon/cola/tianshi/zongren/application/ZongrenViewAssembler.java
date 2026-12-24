package top.egon.cola.tianshi.zongren.application;

import top.egon.cola.platform.tianquan.auth.starter.TianquanCustomerSessionRecordVO;
import top.egon.cola.tianshi.zongren.domain.model.ClientApp;
import top.egon.cola.tianshi.zongren.domain.model.Customer;
import top.egon.cola.tianshi.zongren.domain.model.CustomerIdentity;
import top.egon.cola.tianshi.zongren.domain.model.DeviceSession;
import top.egon.cola.tianshi.zongren.facade.dto.AdminCustomerDetailView;
import top.egon.cola.tianshi.zongren.facade.dto.AdminSessionView;
import top.egon.cola.tianshi.zongren.facade.dto.ClientAppView;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerDeviceView;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerProfileView;
import top.egon.cola.tianshi.zongren.facade.dto.InternalCustomerAuthView;
import top.egon.cola.tianshi.zongren.facade.dto.InternalCustomerSummaryView;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;

final class ZongrenViewAssembler {

    private ZongrenViewAssembler() {
    }

    static CustomerProfileView toProfileView(Customer c) {
        return new CustomerProfileView(
                c.getId(),
                c.getTenantId(),
                c.getCustomerNo(),
                c.getEmail(),
                c.getPhoneE164(),
                c.isPhoneVerified(),
                c.getNickname(),
                c.getAvatarUrl(),
                c.getLocale(),
                c.isEduVerified(),
                c.getEduDomain(),
                c.hasPassword(),
                c.getRegisterAppCode(),
                c.getRegisterSource(),
                c.getStatus(),
                c.getLastLoginAt(),
                c.getCreatedAt()
        );
    }

    static InternalCustomerSummaryView toInternalSummary(Customer c) {
        return new InternalCustomerSummaryView(
                c.getId(),
                c.getTenantId(),
                c.getCustomerNo(),
                c.getEmail(),
                c.getPhoneE164(),
                c.isPhoneVerified(),
                c.getNickname(),
                c.isEduVerified(),
                c.getEduDomain(),
                c.getStatus(),
                c.getRegisterAppCode(),
                c.getCreatedAt()
        );
    }

    static InternalCustomerAuthView toInternalAuthView(
            Customer c,
            String appCode,
            int maxOnlineDevices,
            boolean newlyRegistered
    ) {
        return new InternalCustomerAuthView(
                c.getId(),
                c.getTenantId(),
                c.getCustomerNo(),
                c.getEmail(),
                c.getPhoneE164(),
                c.getNickname(),
                c.getLocale() == null || c.getLocale().isBlank() ? "zh-CN" : c.getLocale(),
                c.isEduVerified(),
                c.getEduDomain() == null ? "" : c.getEduDomain(),
                appCode,
                maxOnlineDevices,
                c.getStatus(),
                newlyRegistered
        );
    }

    static AdminCustomerDetailView.CustomerIdentityView toIdentityView(CustomerIdentity id) {
        return new AdminCustomerDetailView.CustomerIdentityView(
                id.getId(),
                id.getIdentityType(),
                id.getIdentifier(),
                id.isVerified(),
                id.getVerifiedAt(),
                id.getCreatedAt()
        );
    }

    static ClientAppView toClientAppView(ClientApp app) {
        return new ClientAppView(
                app.getId(),
                app.getTenantId(),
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
                app.getCreatedAt(),
                app.getUpdatedAt()
        );
    }

    static CustomerDeviceView toDeviceViewFromActiveRecord(
            TianquanCustomerSessionRecordVO rec,
            DeviceSession dbMeta,
            String currentSessionId,
            Instant now
    ) {
        String channel = firstNonBlank(rec.channel(), dbMeta != null ? dbMeta.getChannel() : null, "desktop");
        String deviceId = firstNonBlank(rec.deviceId(), dbMeta != null ? dbMeta.getDeviceId() : null, "default");
        String appCode = firstNonBlank(rec.appCode(), dbMeta != null ? dbMeta.getAppCode() : null, "smart-reader");
        String deviceName = firstNonBlank(dbMeta != null ? dbMeta.getDeviceName() : null, channel + "-" + deviceId);
        String platform = firstNonBlank(dbMeta != null ? dbMeta.getPlatform() : null, extractPlatform(rec.ua()));
        String ipAddress = firstNonBlank(rec.ip(), dbMeta != null ? dbMeta.getIpAddress() : null, "");
        Instant loginAt = parseInstantOrFallback(rec.loginAt(), dbMeta != null ? dbMeta.getLoginAt() : now);
        Instant lastActiveAt = rec.lastActiveEpochSec() > 0L
                ? Instant.ofEpochSecond(rec.lastActiveEpochSec())
                : (dbMeta != null && dbMeta.getLastActiveAt() != null ? dbMeta.getLastActiveAt() : loginAt);
        Instant expiresAt = parseInstantOrFallback(
                rec.rtExp(),
                parseInstantOrFallback(rec.atExp(), dbMeta != null ? dbMeta.getExpiresAt() : null)
        );
        boolean isCurrent = currentSessionId != null && currentSessionId.equals(rec.sid());
        return new CustomerDeviceView(
                rec.sid(),
                appCode,
                channel,
                deviceId,
                deviceName,
                platform,
                ipAddress,
                isCurrent,
                true,
                loginAt,
                lastActiveAt,
                expiresAt,
                false,
                "",
                null
        );
    }

    static CustomerDeviceView toDeviceViewFromDbSession(
            DeviceSession s,
            Map<String, TianquanCustomerSessionRecordVO> activeSlots,
            String currentSessionId,
            Instant now
    ) {
        String slotKey = TianquanCustomerSessionRecordVO.slotField(s.getChannel(), s.getDeviceId());
        TianquanCustomerSessionRecordVO liveSlot = activeSlots != null ? activeSlots.get(slotKey) : null;
        boolean online = !s.isRevoked()
                && (s.getExpiresAt() == null || s.getExpiresAt().isAfter(now))
                && liveSlot != null
                && s.getSessionId().equals(liveSlot.sid());
        boolean isCurrent = currentSessionId != null && currentSessionId.equals(s.getSessionId());
        return new CustomerDeviceView(
                s.getSessionId(),
                s.getAppCode(),
                s.getChannel(),
                s.getDeviceId(),
                s.getDeviceName(),
                s.getPlatform(),
                s.getIpAddress(),
                isCurrent,
                online,
                s.getLoginAt(),
                s.getLastActiveAt(),
                s.getExpiresAt(),
                s.isRevoked(),
                s.getRevokedReason(),
                s.getRevokedAt()
        );
    }

    static AdminSessionView toAdminSessionView(
            DeviceSession s,
            Map<String, TianquanCustomerSessionRecordVO> activeSlots,
            Instant now
    ) {
        String slotKey = TianquanCustomerSessionRecordVO.slotField(s.getChannel(), s.getDeviceId());
        TianquanCustomerSessionRecordVO liveSlot = activeSlots != null ? activeSlots.get(slotKey) : null;
        boolean online = !s.isRevoked()
                && (s.getExpiresAt() == null || s.getExpiresAt().isAfter(now))
                && liveSlot != null
                && s.getSessionId().equals(liveSlot.sid());
        return new AdminSessionView(
                s.getSessionId(),
                s.getTenantId(),
                s.getCustomerId(),
                s.getEmail(),
                s.getAppCode(),
                s.getChannel(),
                s.getDeviceId(),
                s.getDeviceName(),
                s.getPlatform(),
                s.getIpAddress(),
                online,
                s.getLoginAt(),
                s.getLastActiveAt(),
                s.getExpiresAt(),
                s.isRevoked(),
                s.getRevokedReason(),
                s.getRevokedAt()
        );
    }

    private static Instant parseInstantOrFallback(String rawIso, Instant fallback) {
        if (rawIso != null && !rawIso.isBlank()) {
            try {
                return Instant.parse(rawIso.trim());
            } catch (Exception ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c.trim();
            }
        }
        return "";
    }

    static String extractPlatform(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return "Desktop";
        }
        String ua = userAgent.toLowerCase(Locale.ROOT);
        if (ua.contains("mac os") || ua.contains("macos") || ua.contains("darwin")) {
            return "macOS";
        }
        if (ua.contains("windows")) {
            return "Windows";
        }
        if (ua.contains("iphone") || ua.contains("ipad") || ua.contains("ios")) {
            return "iOS";
        }
        if (ua.contains("android")) {
            return "Android";
        }
        if (ua.contains("linux")) {
            return "Linux";
        }
        return userAgent.length() > 64 ? userAgent.substring(0, 64) : userAgent.trim();
    }
}
