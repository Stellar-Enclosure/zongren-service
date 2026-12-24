package top.egon.cola.tianshi.zongren.application;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import top.egon.cola.platform.tianquan.auth.starter.TianquanCustomerSessionRecordVO;
import top.egon.cola.platform.tianquan.auth.starter.TianquanSessionStore;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.domain.gateway.CustomerGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.DeviceSessionGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.OtpDeliveryGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.OtpStore;
import top.egon.cola.tianshi.zongren.domain.gateway.PasswordHashGateway;
import top.egon.cola.tianshi.zongren.domain.model.Customer;
import top.egon.cola.tianshi.zongren.domain.model.CustomerIdentity;
import top.egon.cola.tianshi.zongren.domain.model.DeviceSession;
import top.egon.cola.tianshi.zongren.domain.model.OtpChallenge;
import top.egon.cola.tianshi.zongren.domain.policy.AcademicEmailClassifier;
import top.egon.cola.tianshi.zongren.domain.policy.ChannelAndDevicePolicy;
import top.egon.cola.tianshi.zongren.domain.policy.PhoneNumberPolicy;
import top.egon.cola.tianshi.zongren.facade.dto.BindEmailRequest;
import top.egon.cola.tianshi.zongren.facade.dto.BindPhoneRequest;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerDeviceView;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerPrincipal;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerProfileView;
import top.egon.cola.tianshi.zongren.facade.dto.SendOtpRequest;
import top.egon.cola.tianshi.zongren.facade.dto.SendOtpResponse;
import top.egon.cola.tianshi.zongren.facade.dto.UpdateCustomerProfileRequest;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ZongrenCustomerApplicationService {

    private final SecureRandom secureRandom = new SecureRandom();

    private final CustomerGateway customerGateway;
    private final DeviceSessionGateway deviceSessionGateway;
    private final TianquanSessionStore tianquanSessionStore;
    private final OtpStore otpStore;
    private final OtpDeliveryGateway otpDeliveryGateway;
    private final PasswordHashGateway passwordHashGateway;
    private final Clock clock;

    static String otpStoreKey(String channel, String destination) {
        if ("SMS".equalsIgnoreCase(channel)) {
            return "sms:" + destination;
        }
        return destination;
    }

    public boolean isCustomerFrozen(long tenantId, long customerId) {
        return customerGateway.findById(tenantId, customerId)
                .map(c -> !c.isActive())
                .orElse(false);
    }

    public SendOtpResponse sendMyBindingOtp(CustomerPrincipal principal, SendOtpRequest request) {
        if (request == null) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        long tenantId = principal.tenantId() != null && principal.tenantId() > 0L ? principal.tenantId() : 1L;
        String channel = resolveOtpChannel(request.channel(), request.email(), request.phone());
        String purpose = (request.purpose() == null || request.purpose().isBlank())
                ? ("SMS".equals(channel) ? "BIND_PHONE" : "BIND_EMAIL")
                : request.purpose().trim().toUpperCase(Locale.ROOT);
        String appCode = ChannelAndDevicePolicy.normalizeAppCode(
                request.appCode() != null && !request.appCode().isBlank() ? request.appCode() : principal.appCode()
        );
        String locale = (request.locale() == null || request.locale().isBlank()) ? "zh-CN" : request.locale().trim();

        final String destination;
        final String emailField;
        final boolean isEduEmail;
        final String eduDomain;
        if ("SMS".equals(channel)) {
            destination = PhoneNumberPolicy.normalizeE164(request.phone(), "CN");
            emailField = null;
            isEduEmail = false;
            eduDomain = "";
        } else {
            var classification = AcademicEmailClassifier.classify(request.email());
            destination = classification.normalizedEmail();
            emailField = destination;
            isEduEmail = classification.academic();
            eduDomain = classification.academic() ? classification.domain() : "";
        }

        String storeKey = otpStoreKey(channel, destination);
        Instant now = clock.instant();
        long nowSec = now.getEpochSecond();
        int cooldown = otpStore.getCooldownSeconds();
        if (cooldown > 0) {
            Optional<OtpChallenge> existing = otpStore.findActive(tenantId, storeKey, nowSec);
            if (existing.isPresent() && (nowSec - existing.get().createdAtEpochSec()) < cooldown) {
                throw new ZongrenBizException(429, "err.otp_cooldown");
            }
        }

        String code = String.format("%06d", secureRandom.nextInt(1_000_000));
        int ttlSec = otpStore.getOtpTtlSeconds();
        OtpChallenge challenge = new OtpChallenge(code, destination, purpose, nowSec, nowSec + ttlSec);
        otpStore.save(tenantId, storeKey, challenge, ttlSec);

        OtpDeliveryGateway.OtpDeliveryReceipt receipt = otpDeliveryGateway.deliverOtp(
                tenantId, channel, destination, code, purpose, locale, appCode, ttlSec
        );
        log.info("Zongren binding {} OTP issued for tenantId={} customerId={} purpose={} status={}",
                channel, tenantId, principal.customerId(), purpose, receipt.deliveryStatus());

        return new SendOtpResponse(
                channel,
                destination,
                emailField,
                purpose,
                ttlSec,
                cooldown,
                isEduEmail,
                eduDomain,
                receipt.deliveryStatus(),
                receipt.sandboxed(),
                otpStore.isDevEchoEnabled() ? code : null
        );
    }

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

    public CustomerProfileView bindPhone(CustomerPrincipal principal, BindPhoneRequest request) {
        if (request == null) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        String phoneE164 = PhoneNumberPolicy.normalizeE164(request.phone(), "CN");
        Instant now = clock.instant();
        String otpKey = otpStoreKey("SMS", phoneE164);
        if (!otpStore.verifyAndConsume(principal.tenantId(), otpKey, request.otpCode(), now.getEpochSecond())) {
            throw new ZongrenBizException(400, "err.otp_invalid");
        }
        customerGateway.findByPhone(principal.tenantId(), phoneE164).ifPresent(other -> {
            if (!other.getId().equals(principal.customerId())) {
                throw new ZongrenBizException(409, "err.phone_already_bound");
            }
        });
        Customer updated = customerGateway.updatePhone(principal.tenantId(), principal.customerId(), phoneE164, true, now);
        customerGateway.upsertIdentity(CustomerIdentity.builder()
                .tenantId(principal.tenantId())
                .customerId(principal.customerId())
                .identityType("MOBILE")
                .identifier(phoneE164)
                .verified(true)
                .verifiedAt(now)
                .createdAt(now)
                .build());
        return ZongrenViewAssembler.toProfileView(updated);
    }

    public CustomerProfileView bindEmail(CustomerPrincipal principal, BindEmailRequest request) {
        if (request == null) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        var classification = AcademicEmailClassifier.classify(request.email());
        Instant now = clock.instant();
        String otpKey = otpStoreKey("EMAIL", classification.normalizedEmail());
        if (!otpStore.verifyAndConsume(principal.tenantId(), otpKey, request.otpCode(), now.getEpochSecond())) {
            throw new ZongrenBizException(400, "err.otp_invalid");
        }
        customerGateway.findByEmail(principal.tenantId(), classification.normalizedEmail()).ifPresent(other -> {
            if (!other.getId().equals(principal.customerId())) {
                throw new ZongrenBizException(409, "err.email_already_bound");
            }
        });
        Customer existing = customerGateway.findById(principal.tenantId(), principal.customerId())
                .orElseThrow(() -> new ZongrenBizException(404, "err.customer_not_found"));
        boolean eduVerified = existing.isEduVerified() || classification.academic();
        String eduDomain = classification.academic() ? classification.domain() : existing.getEduDomain();
        Customer updated = customerGateway.updateEmailAndEdu(
                principal.tenantId(),
                principal.customerId(),
                classification.normalizedEmail(),
                eduVerified,
                eduDomain,
                now
        );
        customerGateway.upsertIdentity(CustomerIdentity.builder()
                .tenantId(principal.tenantId())
                .customerId(principal.customerId())
                .identityType("EMAIL")
                .identifier(classification.normalizedEmail())
                .verified(true)
                .verifiedAt(now)
                .createdAt(now)
                .build());
        if (classification.academic()) {
            customerGateway.upsertIdentity(CustomerIdentity.builder()
                    .tenantId(principal.tenantId())
                    .customerId(principal.customerId())
                    .identityType("EDU_EMAIL")
                    .identifier(classification.normalizedEmail())
                    .verified(true)
                    .verifiedAt(now)
                    .createdAt(now)
                    .build());
        }
        return ZongrenViewAssembler.toProfileView(updated);
    }

    public List<CustomerDeviceView> listMyDevices(CustomerPrincipal principal) {
        long tenantId = principal.tenantId();
        long customerId = principal.customerId();
        Instant now = clock.instant();

        Map<String, TianquanCustomerSessionRecordVO> activeSessions =
                tianquanSessionStore.listCustomerDeviceSessions(tenantId, customerId);
        List<DeviceSession> dbSessions = deviceSessionGateway.listByCustomer(tenantId, customerId);

        Map<String, DeviceSession> dbBySid = new LinkedHashMap<>();
        for (DeviceSession db : dbSessions) {
            if (db.getSessionId() != null && !db.getSessionId().isBlank()) {
                dbBySid.putIfAbsent(db.getSessionId(), db);
            }
        }

        return activeSessions.values().stream()
                .map(rec -> ZongrenViewAssembler.toDeviceViewFromActiveRecord(
                        rec, dbBySid.get(rec.sid()), principal.sessionId(), now
                ))
                .sorted(Comparator
                        .comparing(CustomerDeviceView::currentDevice).reversed()
                        .thenComparing(
                                CustomerDeviceView::lastActiveAt,
                                Comparator.nullsLast(Comparator.reverseOrder())
                        ))
                .toList();
    }

    public void kickMyDevice(CustomerPrincipal principal, String rawTargetSessionId) {
        if (rawTargetSessionId == null || rawTargetSessionId.isBlank()) {
            throw new ZongrenBizException(400, "err.device_not_found");
        }
        long tenantId = principal.tenantId();
        long customerId = principal.customerId();
        Instant now = clock.instant();
        String target = rawTargetSessionId.trim();

        boolean revokedBySid = tianquanSessionStore.revokeCustomerSessionById(tenantId, customerId, target);
        deviceSessionGateway.revokeBySessionId(target, "CUSTOMER_KICKED_DEVICE", now);

        if (!revokedBySid) {
            Map<String, TianquanCustomerSessionRecordVO> activeSessions =
                    tianquanSessionStore.listCustomerDeviceSessions(tenantId, customerId);
            for (Map.Entry<String, TianquanCustomerSessionRecordVO> entry : activeSessions.entrySet()) {
                TianquanCustomerSessionRecordVO rec = entry.getValue();
                if (target.equals(rec.sid())
                        || target.equals(rec.deviceId())
                        || target.equals(entry.getKey())) {
                    tianquanSessionStore.revokeCustomerSessionById(tenantId, customerId, rec.sid());
                    tianquanSessionStore.revokeCustomerDeviceSlot(tenantId, customerId, rec.channel(), rec.deviceId());
                    deviceSessionGateway.revokeBySessionId(rec.sid(), "CUSTOMER_KICKED_DEVICE", now);
                    deviceSessionGateway.revokeActiveByCustomerAndSlot(
                            tenantId, customerId, rec.channel(), rec.deviceId(), null, "CUSTOMER_KICKED_DEVICE", now
                    );
                }
            }
        }
    }

    private static String resolveOtpChannel(String rawChannel, String email, String phone) {
        if (rawChannel != null && !rawChannel.isBlank()) {
            String upper = rawChannel.trim().toUpperCase(Locale.ROOT);
            if ("SMS".equals(upper) || "PHONE".equals(upper) || "MOBILE".equals(upper)) {
                return "SMS";
            }
            if ("EMAIL".equals(upper)) {
                return "EMAIL";
            }
            throw new ZongrenBizException(400, "err.bad_request");
        }
        if ((email == null || email.isBlank()) && phone != null && !phone.isBlank()) {
            return "SMS";
        }
        return "EMAIL";
    }
}
