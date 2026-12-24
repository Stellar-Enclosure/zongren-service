package top.egon.cola.tianshi.zongren.application;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import top.egon.cola.platform.tianquan.auth.starter.TianquanSessionStore;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.domain.gateway.BoduEntitlementGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.ClientAppGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.CustomerGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.DeviceSessionGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.PasswordHashGateway;
import top.egon.cola.tianshi.zongren.domain.model.ClientApp;
import top.egon.cola.tianshi.zongren.domain.model.Customer;
import top.egon.cola.tianshi.zongren.domain.model.CustomerIdentity;
import top.egon.cola.tianshi.zongren.domain.policy.AcademicEmailClassifier;
import top.egon.cola.tianshi.zongren.domain.policy.ChannelAndDevicePolicy;
import top.egon.cola.tianshi.zongren.domain.policy.PhoneNumberPolicy;
import top.egon.cola.tianshi.zongren.facade.dto.InternalAuthenticateOtpRequest;
import top.egon.cola.tianshi.zongren.facade.dto.InternalCustomerAuthView;
import top.egon.cola.tianshi.zongren.facade.dto.InternalRegisterCustomerRequest;
import top.egon.cola.tianshi.zongren.facade.dto.InternalResetPasswordRequest;
import top.egon.cola.tianshi.zongren.facade.dto.InternalVerifyPasswordRequest;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class ZongrenInternalCustomerApplicationService {

    private static final int DEFAULT_MAX_DEVICES = 2;

    private final SecureRandom secureRandom = new SecureRandom();

    private final CustomerGateway customerGateway;
    private final ClientAppGateway clientAppGateway;
    private final DeviceSessionGateway deviceSessionGateway;
    private final BoduEntitlementGateway boduEntitlementGateway;
    private final PasswordHashGateway passwordHashGateway;
    private final TianquanSessionStore tianquanSessionStore;
    private final Clock clock;

    public InternalCustomerAuthView authenticateOtp(long fallbackTenantId, InternalAuthenticateOtpRequest request) {
        if (request == null) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        long tenantId = resolveTenantId(request.tenantId(), fallbackTenantId);
        String channel = resolveChannel(request.channel(), request.email(), request.phone());
        String appCode = ChannelAndDevicePolicy.normalizeAppCode(request.appCode());
        String locale = isBlank(request.locale()) ? "zh-CN" : request.locale().trim();
        Instant now = clock.instant();

        final Customer customer;
        final boolean newlyRegistered;
        if ("SMS".equals(channel)) {
            String phoneE164 = PhoneNumberPolicy.normalizeE164(request.phone(), "CN");
            Optional<Customer> existingOpt = customerGateway.findByPhone(tenantId, phoneE164);
            if (existingOpt.isEmpty()) {
                customer = customerGateway.create(Customer.builder()
                        .tenantId(tenantId)
                        .customerNo(generateCustomerNo())
                        .email(null)
                        .phoneE164(phoneE164)
                        .phoneVerified(true)
                        .passwordHash("")
                        .nickname(PhoneNumberPolicy.defaultNickname(phoneE164, request.nickname()))
                        .avatarUrl("")
                        .locale(locale)
                        .eduVerified(false)
                        .eduDomain("")
                        .registerAppCode(appCode)
                        .registerSource("MOBILE_OTP")
                        .status("ACTIVE")
                        .lastLoginAt(now)
                        .createdAt(now)
                        .updatedAt(now)
                        .build());
                upsertMobileIdentity(tenantId, customer.getId(), phoneE164, now);
                boduEntitlementGateway.bootstrapNewCustomer(tenantId, customer.getId(), appCode, false);
                newlyRegistered = true;
            } else {
                customer = existingOpt.get();
                if (!customer.isActive()) {
                    throw new ZongrenBizException(403, "err.customer_suspended");
                }
                customerGateway.updateLoginAndEdu(
                        tenantId, customer.getId(), customer.isEduVerified(), customer.getEduDomain(), now
                );
                upsertMobileIdentity(tenantId, customer.getId(), phoneE164, now);
                customer.setLastLoginAt(now);
                newlyRegistered = false;
            }
        } else {
            var classification = AcademicEmailClassifier.classify(request.email());
            Optional<Customer> existingOpt = customerGateway.findByEmail(tenantId, classification.normalizedEmail());
            if (existingOpt.isEmpty()) {
                customer = customerGateway.create(Customer.builder()
                        .tenantId(tenantId)
                        .customerNo(generateCustomerNo())
                        .email(classification.normalizedEmail())
                        .passwordHash("")
                        .nickname(AcademicEmailClassifier.defaultNickname(
                                classification.normalizedEmail(), request.nickname()
                        ))
                        .avatarUrl("")
                        .locale(locale)
                        .eduVerified(classification.academic())
                        .eduDomain(classification.academic() ? classification.domain() : "")
                        .registerAppCode(appCode)
                        .registerSource("EMAIL_OTP")
                        .status("ACTIVE")
                        .lastLoginAt(now)
                        .createdAt(now)
                        .updatedAt(now)
                        .build());
                upsertEmailIdentities(tenantId, customer.getId(), classification, now);
                boduEntitlementGateway.bootstrapNewCustomer(tenantId, customer.getId(), appCode, customer.isEduVerified());
                newlyRegistered = true;
            } else {
                customer = existingOpt.get();
                if (!customer.isActive()) {
                    throw new ZongrenBizException(403, "err.customer_suspended");
                }
                boolean eduVerified = customer.isEduVerified() || classification.academic();
                String eduDomain = classification.academic() ? classification.domain() : customer.getEduDomain();
                customerGateway.updateLoginAndEdu(tenantId, customer.getId(), eduVerified, eduDomain, now);
                upsertEmailIdentities(tenantId, customer.getId(), classification, now);
                customer.setEduVerified(eduVerified);
                customer.setEduDomain(eduDomain);
                customer.setLastLoginAt(now);
                newlyRegistered = false;
            }
        }

        int maxOnlineDevices = resolveMaxDevices(tenantId, customer.getId(), appCode);
        return ZongrenViewAssembler.toInternalAuthView(customer, appCode, maxOnlineDevices, newlyRegistered);
    }

    public InternalCustomerAuthView register(long fallbackTenantId, InternalRegisterCustomerRequest request) {
        if (request == null || (isBlank(request.email()) && isBlank(request.phone()))) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        long tenantId = resolveTenantId(request.tenantId(), fallbackTenantId);
        String appCode = ChannelAndDevicePolicy.normalizeAppCode(request.appCode());
        String locale = isBlank(request.locale()) ? "zh-CN" : request.locale().trim();
        Instant now = clock.instant();

        AcademicEmailClassifier.EmailClassification emailClassification = null;
        if (!isBlank(request.email())) {
            emailClassification = AcademicEmailClassifier.classify(request.email());
            if (customerGateway.findByEmail(tenantId, emailClassification.normalizedEmail()).isPresent()) {
                throw new ZongrenBizException(409, "err.email_already_registered");
            }
        }

        String phoneE164 = null;
        if (!isBlank(request.phone())) {
            phoneE164 = PhoneNumberPolicy.normalizeE164(request.phone(), "CN");
            if (customerGateway.findByPhone(tenantId, phoneE164).isPresent()) {
                throw new ZongrenBizException(409, "err.phone_already_registered");
            }
        }

        String resolvedPasswordHash = "";
        if (!isBlank(request.passwordHash())) {
            resolvedPasswordHash = request.passwordHash().trim();
        } else if (!isBlank(request.password())) {
            resolvedPasswordHash = passwordHashGateway.hash(request.password().trim());
        }

        String nickname = emailClassification != null
                ? AcademicEmailClassifier.defaultNickname(emailClassification.normalizedEmail(), request.nickname())
                : PhoneNumberPolicy.defaultNickname(phoneE164, request.nickname());
        boolean eduVerified = emailClassification != null && emailClassification.academic();
        String eduDomain = eduVerified ? emailClassification.domain() : "";
        String registerSource = emailClassification != null ? "EMAIL_OTP" : "MOBILE_OTP";

        Customer created = customerGateway.create(Customer.builder()
                .tenantId(tenantId)
                .customerNo(generateCustomerNo())
                .email(emailClassification != null ? emailClassification.normalizedEmail() : null)
                .phoneE164(phoneE164)
                .phoneVerified(phoneE164 != null)
                .passwordHash(resolvedPasswordHash)
                .nickname(nickname)
                .avatarUrl("")
                .locale(locale)
                .eduVerified(eduVerified)
                .eduDomain(eduDomain)
                .registerAppCode(appCode)
                .registerSource(registerSource)
                .status("ACTIVE")
                .lastLoginAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build());

        if (emailClassification != null) {
            upsertEmailIdentities(tenantId, created.getId(), emailClassification, now);
        }
        if (phoneE164 != null) {
            upsertMobileIdentity(tenantId, created.getId(), phoneE164, now);
        }

        boduEntitlementGateway.bootstrapNewCustomer(tenantId, created.getId(), appCode, created.isEduVerified());
        int maxOnlineDevices = resolveMaxDevices(tenantId, created.getId(), appCode);
        return ZongrenViewAssembler.toInternalAuthView(created, appCode, maxOnlineDevices, true);
    }

    public InternalCustomerAuthView verifyPassword(long fallbackTenantId, InternalVerifyPasswordRequest request) {
        if (request == null || isBlank(request.identifier())) {
            throw new ZongrenBizException(401, "err.invalid_credentials");
        }
        String rawPassword = !isBlank(request.rawPassword()) ? request.rawPassword() : request.password();
        if (isBlank(rawPassword)) {
            throw new ZongrenBizException(401, "err.invalid_credentials");
        }
        long tenantId = resolveTenantId(request.tenantId(), fallbackTenantId);
        String identifier = request.identifier().trim();

        final Optional<Customer> customerOpt;
        if (identifier.contains("@")) {
            final AcademicEmailClassifier.EmailClassification classification;
            try {
                classification = AcademicEmailClassifier.classify(identifier);
            } catch (ZongrenBizException ex) {
                throw new ZongrenBizException(401, "err.invalid_credentials");
            }
            customerOpt = customerGateway.findByEmail(tenantId, classification.normalizedEmail());
        } else {
            final String phoneE164;
            try {
                phoneE164 = PhoneNumberPolicy.normalizeE164(identifier, "CN");
            } catch (ZongrenBizException ex) {
                throw new ZongrenBizException(401, "err.invalid_credentials");
            }
            customerOpt = customerGateway.findByPhone(tenantId, phoneE164);
        }

        Customer customer = customerOpt
                .orElseThrow(() -> new ZongrenBizException(401, "err.invalid_credentials"));
        if (!customer.hasPassword() || !passwordHashGateway.matches(rawPassword, customer.getPasswordHash())) {
            throw new ZongrenBizException(401, "err.invalid_credentials");
        }
        if (!customer.isActive()) {
            throw new ZongrenBizException(403, "err.customer_suspended");
        }

        Instant now = clock.instant();
        customerGateway.updateLoginAndEdu(tenantId, customer.getId(), customer.isEduVerified(), customer.getEduDomain(), now);
        customer.setLastLoginAt(now);

        String appCode = ChannelAndDevicePolicy.normalizeAppCode(request.appCode());
        int maxOnlineDevices = resolveMaxDevices(tenantId, customer.getId(), appCode);
        return ZongrenViewAssembler.toInternalAuthView(customer, appCode, maxOnlineDevices, false);
    }

    public void resetPassword(long fallbackTenantId, InternalResetPasswordRequest request) {
        if (request == null) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        long tenantId = resolveTenantId(request.tenantId(), fallbackTenantId);
        String channel = resolveChannel(request.channel(), request.email(), request.phone());

        final Customer customer;
        if ("SMS".equals(channel)) {
            String phoneE164 = PhoneNumberPolicy.normalizeE164(request.phone(), "CN");
            customer = customerGateway.findByPhone(tenantId, phoneE164)
                    .orElseThrow(() -> new ZongrenBizException(404, "err.customer_not_found"));
        } else {
            var classification = AcademicEmailClassifier.classify(request.email());
            customer = customerGateway.findByEmail(tenantId, classification.normalizedEmail())
                    .orElseThrow(() -> new ZongrenBizException(404, "err.customer_not_found"));
        }

        final String nextHash;
        if (!isBlank(request.passwordHash())) {
            nextHash = request.passwordHash().trim();
        } else if (!isBlank(request.newPassword())) {
            nextHash = passwordHashGateway.hash(request.newPassword().trim());
        } else {
            throw new ZongrenBizException(400, "err.bad_request");
        }

        Instant now = clock.instant();
        customerGateway.updatePasswordHash(tenantId, customer.getId(), nextHash, now);
        tianquanSessionStore.revokeAllCustomerSessions(tenantId, customer.getId());
        deviceSessionGateway.revokeAllByCustomer(tenantId, customer.getId(), "PASSWORD_RESET", now);
    }

    private int resolveMaxDevices(long tenantId, long customerId, String appCode) {
        ClientApp clientApp = clientAppGateway.findFirstByAppCode(tenantId, appCode).orElse(null);
        int defaultMax = clientApp != null ? clientApp.getDefaultMaxDevices() : DEFAULT_MAX_DEVICES;
        return boduEntitlementGateway.resolveMaxOnlineDevices(tenantId, customerId, appCode, defaultMax);
    }

    private void upsertMobileIdentity(long tenantId, long customerId, String phoneE164, Instant now) {
        customerGateway.upsertIdentity(CustomerIdentity.builder()
                .tenantId(tenantId)
                .customerId(customerId)
                .identityType("MOBILE")
                .identifier(phoneE164)
                .verified(true)
                .verifiedAt(now)
                .createdAt(now)
                .build());
    }

    private void upsertEmailIdentities(
            long tenantId,
            long customerId,
            AcademicEmailClassifier.EmailClassification classification,
            Instant now
    ) {
        customerGateway.upsertIdentity(CustomerIdentity.builder()
                .tenantId(tenantId)
                .customerId(customerId)
                .identityType("EMAIL")
                .identifier(classification.normalizedEmail())
                .verified(true)
                .verifiedAt(now)
                .createdAt(now)
                .build());
        if (classification.academic()) {
            customerGateway.upsertIdentity(CustomerIdentity.builder()
                    .tenantId(tenantId)
                    .customerId(customerId)
                    .identityType("EDU_EMAIL")
                    .identifier(classification.normalizedEmail())
                    .verified(true)
                    .verifiedAt(now)
                    .createdAt(now)
                    .build());
        }
    }

    private String generateCustomerNo() {
        byte[] bytes = new byte[6];
        secureRandom.nextBytes(bytes);
        StringBuilder sb = new StringBuilder("ZR");
        for (byte b : bytes) {
            sb.append(String.format("%02X", b));
        }
        return sb.toString();
    }

    private static long resolveTenantId(Long requestedTenantId, long fallbackTenantId) {
        if (requestedTenantId != null && requestedTenantId > 0L) {
            return requestedTenantId;
        }
        return fallbackTenantId > 0L ? fallbackTenantId : 1L;
    }

    private static String resolveChannel(String rawChannel, String email, String phone) {
        if (!isBlank(rawChannel)) {
            String upper = rawChannel.trim().toUpperCase(Locale.ROOT);
            if ("SMS".equals(upper) || "PHONE".equals(upper) || "MOBILE".equals(upper)) {
                return "SMS";
            }
            if ("EMAIL".equals(upper)) {
                return "EMAIL";
            }
            throw new ZongrenBizException(400, "err.bad_request");
        }
        if (isBlank(email) && !isBlank(phone)) {
            return "SMS";
        }
        return "EMAIL";
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
