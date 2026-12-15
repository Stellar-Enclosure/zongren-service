package top.egon.cola.tianshi.zongren.application;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.domain.gateway.CustomerGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.DeviceSessionGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.MultiDeviceSessionStore;
import top.egon.cola.tianshi.zongren.domain.gateway.PasswordHashGateway;
import top.egon.cola.tianshi.zongren.domain.model.ActiveDeviceSlot;
import top.egon.cola.tianshi.zongren.domain.model.Customer;
import top.egon.cola.tianshi.zongren.domain.model.DeviceSession;
import top.egon.cola.tianshi.zongren.domain.policy.ChannelAndDevicePolicy;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerDeviceView;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerPrincipal;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerProfileView;
import top.egon.cola.tianshi.zongren.facade.dto.UpdateCustomerProfileRequest;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ZongrenCustomerApplicationService {

    private final CustomerGateway customerGateway;
    private final DeviceSessionGateway deviceSessionGateway;
    private final MultiDeviceSessionStore multiDeviceSessionStore;
    private final PasswordHashGateway passwordHashGateway;
    private final Clock clock;

    public CustomerProfileView getMyProfile(CustomerPrincipal principal) {
        Customer customer = customerGateway.findById(principal.tenantId(), principal.customerId())
                .orElseThrow(() -> new ZongrenBizException(404, "err.customer_not_found"));
        return ZongrenViewAssembler.toProfileView(customer);
    }

    public CustomerProfileView updateMyProfile(CustomerPrincipal principal, UpdateCustomerProfileRequest request) {
        if (request == null) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        Customer existing = customerGateway.findById(principal.tenantId(), principal.customerId())
                .orElseThrow(() -> new ZongrenBizException(404, "err.customer_not_found"));

        String nextNickname = (request.nickname() != null && !request.nickname().isBlank())
                ? request.nickname().trim()
                : existing.getNickname();
        String nextAvatar = request.avatarUrl() != null ? request.avatarUrl().trim() : existing.getAvatarUrl();
        String nextLocale = (request.locale() != null && !request.locale().isBlank())
                ? request.locale().trim()
                : existing.getLocale();
        String nextPasswordHash = existing.getPasswordHash();
        if (request.password() != null && !request.password().isBlank()) {
            if (request.password().trim().length() < 8) {
                throw new ZongrenBizException(400, "err.password_too_short");
            }
            nextPasswordHash = passwordHashGateway.hash(request.password().trim());
        }

        Customer updated = customerGateway.updateProfile(
                principal.tenantId(),
                principal.customerId(),
                nextNickname,
                nextAvatar,
                nextLocale,
                nextPasswordHash,
                clock.instant()
        );
        return ZongrenViewAssembler.toProfileView(updated);
    }

    public List<CustomerDeviceView> listMyDevices(CustomerPrincipal principal) {
        Instant now = clock.instant();
        Map<String, ActiveDeviceSlot> activeSlots = multiDeviceSessionStore.listActiveSlots(
                principal.tenantId(), principal.customerId(), now.getEpochSecond()
        );
        List<DeviceSession> sessions = deviceSessionGateway.listByCustomer(principal.tenantId(), principal.customerId());
        return sessions.stream()
                .map(s -> ZongrenViewAssembler.toDeviceView(s, activeSlots, principal.sessionId(), now))
                .toList();
    }

    public void kickMyDevice(CustomerPrincipal principal, String rawTargetDeviceId) {
        if (rawTargetDeviceId == null || rawTargetDeviceId.isBlank()) {
            throw new ZongrenBizException(400, "err.device_not_found");
        }
        Instant now = clock.instant();
        String target = rawTargetDeviceId.trim();
        Map<String, ActiveDeviceSlot> activeSlots = multiDeviceSessionStore.listActiveSlots(
                principal.tenantId(), principal.customerId(), now.getEpochSecond()
        );

        boolean matched = false;
        for (Map.Entry<String, ActiveDeviceSlot> entry : activeSlots.entrySet()) {
            ActiveDeviceSlot slot = entry.getValue();
            if (target.equals(slot.getDeviceId())
                    || target.equals(entry.getKey())
                    || target.equals(slot.getSessionId())) {
                multiDeviceSessionStore.removeSlot(principal.tenantId(), principal.customerId(), entry.getKey());
                deviceSessionGateway.revokeBySessionId(slot.getSessionId(), "CUSTOMER_KICKED_DEVICE", now);
                deviceSessionGateway.revokeActiveByCustomerAndSlot(
                        principal.tenantId(), principal.customerId(), slot.getChannel(), slot.getDeviceId(), null, "CUSTOMER_KICKED_DEVICE", now
                );
                matched = true;
            }
        }

        if (!matched) {
            String normalizedDeviceId = ChannelAndDevicePolicy.normalizeDeviceId(target);
            for (String ch : List.of("desktop", "web", "mobile")) {
                multiDeviceSessionStore.removeSlot(
                        principal.tenantId(),
                        principal.customerId(),
                        ChannelAndDevicePolicy.buildSlotField(ch, normalizedDeviceId)
                );
                deviceSessionGateway.revokeActiveByCustomerAndSlot(
                        principal.tenantId(),
                        principal.customerId(),
                        ch,
                        normalizedDeviceId,
                        null,
                        "CUSTOMER_KICKED_DEVICE",
                        now
                );
            }
            deviceSessionGateway.revokeBySessionId(target, "CUSTOMER_KICKED_DEVICE", now);
        }
    }
}
