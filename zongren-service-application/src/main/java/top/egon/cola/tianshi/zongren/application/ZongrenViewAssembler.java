package top.egon.cola.tianshi.zongren.application;

import top.egon.cola.tianshi.zongren.domain.model.ActiveDeviceSlot;
import top.egon.cola.tianshi.zongren.domain.model.ClientApp;
import top.egon.cola.tianshi.zongren.domain.model.Customer;
import top.egon.cola.tianshi.zongren.domain.model.CustomerIdentity;
import top.egon.cola.tianshi.zongren.domain.model.DeviceSession;
import top.egon.cola.tianshi.zongren.domain.policy.ChannelAndDevicePolicy;
import top.egon.cola.tianshi.zongren.facade.dto.AdminCustomerDetailView;
import top.egon.cola.tianshi.zongren.facade.dto.AdminSessionView;
import top.egon.cola.tianshi.zongren.facade.dto.ClientAppView;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerDeviceView;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerProfileView;
import top.egon.cola.tianshi.zongren.facade.dto.InternalCustomerSummaryView;

import java.time.Instant;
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

    static CustomerDeviceView toDeviceView(
            DeviceSession s,
            Map<String, ActiveDeviceSlot> activeSlots,
            String currentSessionId,
            Instant now
    ) {
        String slotKey = ChannelAndDevicePolicy.buildSlotField(s.getChannel(), s.getDeviceId());
        ActiveDeviceSlot liveSlot = activeSlots.get(slotKey);
        boolean online = !s.isRevoked()
                && s.getExpiresAt() != null
                && s.getExpiresAt().isAfter(now)
                && liveSlot != null
                && s.getSessionId().equals(liveSlot.getSessionId());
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
            Map<String, ActiveDeviceSlot> activeSlots,
            Instant now
    ) {
        String slotKey = ChannelAndDevicePolicy.buildSlotField(s.getChannel(), s.getDeviceId());
        ActiveDeviceSlot liveSlot = activeSlots != null ? activeSlots.get(slotKey) : null;
        boolean online = !s.isRevoked()
                && s.getExpiresAt() != null
                && s.getExpiresAt().isAfter(now)
                && liveSlot != null
                && s.getSessionId().equals(liveSlot.getSessionId());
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
}
