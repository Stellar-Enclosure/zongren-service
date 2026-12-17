package top.egon.cola.tianshi.zongren.application;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.common.ZongrenOAuth2Exception;
import top.egon.cola.tianshi.zongren.domain.gateway.BoduEntitlementGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.ClientAppGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.CustomerGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.CustomerJwtGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.DeviceSessionGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.MultiDeviceSessionStore;
import top.egon.cola.tianshi.zongren.domain.gateway.OAuthCodeGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.OtpDeliveryGateway;
import top.egon.cola.tianshi.zongren.domain.gateway.OtpStore;
import top.egon.cola.tianshi.zongren.domain.gateway.PasswordHashGateway;
import top.egon.cola.tianshi.zongren.domain.model.ActiveDeviceSlot;
import top.egon.cola.tianshi.zongren.domain.model.ClientApp;
import top.egon.cola.tianshi.zongren.domain.model.Customer;
import top.egon.cola.tianshi.zongren.domain.model.CustomerIdentity;
import top.egon.cola.tianshi.zongren.domain.model.DeviceSession;
import top.egon.cola.tianshi.zongren.domain.model.IssuedTokenPair;
import top.egon.cola.tianshi.zongren.domain.model.OAuthAuthorizationCode;
import top.egon.cola.tianshi.zongren.domain.model.OtpChallenge;
import top.egon.cola.tianshi.zongren.domain.model.VerifiedCustomerToken;
import top.egon.cola.tianshi.zongren.domain.policy.AcademicEmailClassifier;
import top.egon.cola.tianshi.zongren.domain.policy.ChannelAndDevicePolicy;
import top.egon.cola.tianshi.zongren.domain.policy.PhoneNumberPolicy;
import top.egon.cola.tianshi.zongren.domain.policy.PkcePolicy;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerAuthTokenResponse;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerLoginOtpRequest;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerLoginPasswordRequest;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerPrincipal;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerRegisterRequest;
import top.egon.cola.tianshi.zongren.facade.dto.LogoutRequest;
import top.egon.cola.tianshi.zongren.facade.dto.OAuth2AuthorizeRequest;
import top.egon.cola.tianshi.zongren.facade.dto.OAuth2AuthorizeResponse;
import top.egon.cola.tianshi.zongren.facade.dto.OAuth2TokenRequest;
import top.egon.cola.tianshi.zongren.facade.dto.OAuth2TokenResponse;
import top.egon.cola.tianshi.zongren.facade.dto.PublicClientMetaView;
import top.egon.cola.tianshi.zongren.facade.dto.ResetPasswordRequest;
import top.egon.cola.tianshi.zongren.facade.dto.SendOtpRequest;
import top.egon.cola.tianshi.zongren.facade.dto.SendOtpResponse;
import top.egon.cola.tianshi.zongren.facade.dto.TokenRefreshRequest;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ZongrenAuthApplicationService {

    private static final int DEFAULT_ACCESS_TTL_SEC = 1800;
    private static final int DEFAULT_REFRESH_TTL_SEC = 2592000;
    private static final int DEFAULT_MAX_DEVICES = 2;
    private static final long OAUTH_CODE_TTL_SEC = 300L;

    private final SecureRandom secureRandom = new SecureRandom();

    private final ClientAppGateway clientAppGateway;
    private final CustomerGateway customerGateway;
    private final DeviceSessionGateway deviceSessionGateway;
    private final OAuthCodeGateway oauthCodeGateway;
    private final MultiDeviceSessionStore multiDeviceSessionStore;
    private final OtpStore otpStore;
    private final OtpDeliveryGateway otpDeliveryGateway;
    private final CustomerJwtGateway customerJwtGateway;
    private final PasswordHashGateway passwordHashGateway;
    private final BoduEntitlementGateway boduEntitlementGateway;
    private final Clock clock;

    static String otpStoreKey(String channel, String destination) {
        if ("SMS".equalsIgnoreCase(channel)) {
            return "sms:" + destination;
        }
        return destination;
    }

    public SendOtpResponse sendOtp(SendOtpRequest request) {
        if (request == null) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        String channel = resolveOtpChannel(request.channel(), request.email(), request.phone());
        long tenantId = resolveTenantId(request.tenantId());
        String purpose = (request.purpose() == null || request.purpose().isBlank())
                ? "LOGIN_OR_REGISTER"
                : request.purpose().trim().toUpperCase(Locale.ROOT);
        String appCode = ChannelAndDevicePolicy.normalizeAppCode(request.appCode());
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
        OtpChallenge challenge = new OtpChallenge(
                code,
                destination,
                purpose,
                nowSec,
                nowSec + ttlSec
        );
        otpStore.save(tenantId, storeKey, challenge, ttlSec);

        OtpDeliveryGateway.OtpDeliveryReceipt receipt = otpDeliveryGateway.deliverOtp(
                tenantId, channel, destination, code, purpose, locale, appCode, ttlSec
        );

        log.info("Zongren {} OTP issued for tenantId={} purpose={} deliveryStatus={} sandboxed={}",
                channel, tenantId, purpose, receipt.deliveryStatus(), receipt.sandboxed());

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

    public CustomerAuthTokenResponse register(CustomerRegisterRequest request, String userAgent, String ipAddress) {
        if (request == null) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        long tenantId = resolveTenantId(request.tenantId());
        Instant now = clock.instant();
        String passwordHash = "";
        if (request.password() != null && !request.password().isBlank()) {
            if (request.password().trim().length() < 8) {
                throw new ZongrenBizException(400, "err.password_too_short");
            }
            passwordHash = passwordHashGateway.hash(request.password().trim());
        }
        String appCode = ChannelAndDevicePolicy.normalizeAppCode(request.appCode());
        String locale = (request.locale() == null || request.locale().isBlank()) ? "zh-CN" : request.locale().trim();

        boolean mobileMode = isBlank(request.email()) && !isBlank(request.phone());
        Customer created;
        if (mobileMode) {
            String phoneE164 = PhoneNumberPolicy.normalizeE164(request.phone(), "CN");
            if (!otpStore.verifyAndConsume(tenantId, otpStoreKey("SMS", phoneE164), request.otpCode(), now.getEpochSecond())) {
                throw new ZongrenBizException(400, "err.otp_invalid");
            }
            if (customerGateway.findByPhone(tenantId, phoneE164).isPresent()) {
                throw new ZongrenBizException(409, "err.phone_already_registered");
            }
            created = createNewMobileCustomer(
                    tenantId,
                    phoneE164,
                    passwordHash,
                    PhoneNumberPolicy.defaultNickname(phoneE164, request.nickname()),
                    locale,
                    appCode,
                    now
            );
        } else {
            var classification = AcademicEmailClassifier.classify(request.email());
            if (!otpStore.verifyAndConsume(tenantId, otpStoreKey("EMAIL", classification.normalizedEmail()), request.otpCode(), now.getEpochSecond())) {
                throw new ZongrenBizException(400, "err.otp_invalid");
            }
            if (customerGateway.findByEmail(tenantId, classification.normalizedEmail()).isPresent()) {
                throw new ZongrenBizException(409, "err.email_already_registered");
            }
            created = createNewCustomerWithIdentities(
                    tenantId,
                    classification,
                    passwordHash,
                    AcademicEmailClassifier.defaultNickname(classification.normalizedEmail(), request.nickname()),
                    locale,
                    appCode,
                    "EMAIL_OTP",
                    now
            );
        }

        boduEntitlementGateway.bootstrapNewCustomer(tenantId, created.getId(), appCode, created.isEduVerified());

        return issueDeviceSessionAndTokens(
                created,
                appCode,
                request.channel(),
                request.deviceId(),
                request.deviceName(),
                userAgent,
                ipAddress,
                now
        );
    }

    public CustomerAuthTokenResponse loginWithOtp(CustomerLoginOtpRequest request, String userAgent, String ipAddress) {
        if (request == null) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        long tenantId = resolveTenantId(request.tenantId());
        Instant now = clock.instant();
        String appCode = ChannelAndDevicePolicy.normalizeAppCode(request.appCode());
        boolean mobileMode = isBlank(request.email()) && !isBlank(request.phone());

        Customer customer;
        if (mobileMode) {
            String phoneE164 = PhoneNumberPolicy.normalizeE164(request.phone(), "CN");
            if (!otpStore.verifyAndConsume(tenantId, otpStoreKey("SMS", phoneE164), request.otpCode(), now.getEpochSecond())) {
                throw new ZongrenBizException(400, "err.otp_invalid");
            }
            Optional<Customer> existingOpt = customerGateway.findByPhone(tenantId, phoneE164);
            if (existingOpt.isEmpty()) {
                customer = createNewMobileCustomer(
                        tenantId,
                        phoneE164,
                        "",
                        PhoneNumberPolicy.defaultNickname(phoneE164, request.nickname()),
                        "zh-CN",
                        appCode,
                        now
                );
                boduEntitlementGateway.bootstrapNewCustomer(tenantId, customer.getId(), appCode, false);
            } else {
                customer = existingOpt.get();
                if (!customer.isActive()) {
                    throw new ZongrenBizException(403, "err.customer_suspended");
                }
                customerGateway.updateLoginAndEdu(tenantId, customer.getId(), customer.isEduVerified(), customer.getEduDomain(), now);
                recordVerifiedMobileIdentity(tenantId, customer.getId(), phoneE164, now);
                customer.setLastLoginAt(now);
            }
        } else {
            var classification = AcademicEmailClassifier.classify(request.email());
            if (!otpStore.verifyAndConsume(tenantId, otpStoreKey("EMAIL", classification.normalizedEmail()), request.otpCode(), now.getEpochSecond())) {
                throw new ZongrenBizException(400, "err.otp_invalid");
            }
            Optional<Customer> existingOpt = customerGateway.findByEmail(tenantId, classification.normalizedEmail());
            if (existingOpt.isEmpty()) {
                customer = createNewCustomerWithIdentities(
                        tenantId,
                        classification,
                        "",
                        AcademicEmailClassifier.defaultNickname(classification.normalizedEmail(), request.nickname()),
                        "zh-CN",
                        appCode,
                        "EMAIL_OTP",
                        now
                );
                boduEntitlementGateway.bootstrapNewCustomer(tenantId, customer.getId(), appCode, customer.isEduVerified());
            } else {
                customer = existingOpt.get();
                if (!customer.isActive()) {
                    throw new ZongrenBizException(403, "err.customer_suspended");
                }
                boolean eduVerified = customer.isEduVerified() || classification.academic();
                String eduDomain = classification.academic() ? classification.domain() : customer.getEduDomain();
                customerGateway.updateLoginAndEdu(tenantId, customer.getId(), eduVerified, eduDomain, now);
                recordVerifiedEmailIdentities(tenantId, customer.getId(), classification, now);
                customer.setEduVerified(eduVerified);
                customer.setEduDomain(eduDomain);
                customer.setLastLoginAt(now);
            }
        }

        return issueDeviceSessionAndTokens(
                customer,
                appCode,
                request.channel(),
                request.deviceId(),
                request.deviceName(),
                userAgent,
                ipAddress,
                now
        );
    }

    public CustomerAuthTokenResponse loginWithPassword(CustomerLoginPasswordRequest request, String userAgent, String ipAddress) {
        if (request == null || request.password() == null || request.password().isBlank()) {
            throw new ZongrenBizException(401, "err.invalid_credentials");
        }
        String rawIdentifier = firstNonBlank(request.identifier(), request.email(), request.phone());
        if (isBlank(rawIdentifier)) {
            throw new ZongrenBizException(401, "err.invalid_credentials");
        }
        long tenantId = resolveTenantId(request.tenantId());
        Instant now = clock.instant();

        Optional<Customer> customerOpt;
        if (rawIdentifier.contains("@")) {
            var classification = AcademicEmailClassifier.classify(rawIdentifier);
            customerOpt = customerGateway.findByEmail(tenantId, classification.normalizedEmail());
        } else {
            String phoneE164 = PhoneNumberPolicy.normalizeE164(rawIdentifier, "CN");
            customerOpt = customerGateway.findByPhone(tenantId, phoneE164);
        }

        Customer customer = customerOpt
                .orElseThrow(() -> new ZongrenBizException(401, "err.invalid_credentials"));
        if (!customer.isActive()) {
            throw new ZongrenBizException(403, "err.customer_suspended");
        }
        if (!customer.hasPassword()) {
            throw new ZongrenBizException(400, "err.password_not_configured");
        }
        if (!passwordHashGateway.matches(request.password(), customer.getPasswordHash())) {
            throw new ZongrenBizException(401, "err.invalid_credentials");
        }

        customerGateway.updateLoginAndEdu(tenantId, customer.getId(), customer.isEduVerified(), customer.getEduDomain(), now);
        customer.setLastLoginAt(now);

        String appCode = ChannelAndDevicePolicy.normalizeAppCode(request.appCode());
        return issueDeviceSessionAndTokens(
                customer,
                appCode,
                request.channel(),
                request.deviceId(),
                request.deviceName(),
                userAgent,
                ipAddress,
                now
        );
    }

    public void resetPassword(ResetPasswordRequest request) {
        if (request == null || isBlank(request.newPassword()) || request.newPassword().trim().length() < 8) {
            throw new ZongrenBizException(400, "err.password_too_short");
        }
        long tenantId = resolveTenantId(request.tenantId());
        String channel = resolveOtpChannel(request.channel(), request.email(), request.phone());
        Instant now = clock.instant();

        Customer customer;
        if ("SMS".equals(channel)) {
            String phoneE164 = PhoneNumberPolicy.normalizeE164(request.phone(), "CN");
            if (!otpStore.verifyAndConsume(tenantId, otpStoreKey("SMS", phoneE164), request.otpCode(), now.getEpochSecond())) {
                throw new ZongrenBizException(400, "err.otp_invalid");
            }
            customer = customerGateway.findByPhone(tenantId, phoneE164)
                    .orElseThrow(() -> new ZongrenBizException(404, "err.customer_not_found"));
        } else {
            var classification = AcademicEmailClassifier.classify(request.email());
            if (!otpStore.verifyAndConsume(tenantId, otpStoreKey("EMAIL", classification.normalizedEmail()), request.otpCode(), now.getEpochSecond())) {
                throw new ZongrenBizException(400, "err.otp_invalid");
            }
            customer = customerGateway.findByEmail(tenantId, classification.normalizedEmail())
                    .orElseThrow(() -> new ZongrenBizException(404, "err.customer_not_found"));
        }
        if (!customer.isActive()) {
            throw new ZongrenBizException(403, "err.customer_suspended");
        }
        customerGateway.updatePasswordHash(tenantId, customer.getId(), passwordHashGateway.hash(request.newPassword().trim()), now);
        if (request.revokeOtherSessions() == null || Boolean.TRUE.equals(request.revokeOtherSessions())) {
            multiDeviceSessionStore.removeAllSlots(tenantId, customer.getId());
            deviceSessionGateway.revokeAllByCustomer(tenantId, customer.getId(), "PASSWORD_RESET", now);
        }
    }

    public PublicClientMetaView getPublicClientMeta(String clientId) {
        if (isBlank(clientId)) {
            throw new ZongrenBizException(400, "err.client_not_found");
        }
        ClientApp app = clientAppGateway.findByClientId(clientId.trim())
                .filter(a -> "ACTIVE".equalsIgnoreCase(a.getStatus()))
                .orElseThrow(() -> new ZongrenBizException(404, "err.client_not_found"));
        return new PublicClientMetaView(
                app.getClientId(),
                app.getAppCode(),
                app.getAppNameZh(),
                app.getAppNameEn(),
                app.getAllowedChannels(),
                app.getDefaultMaxDevices()
        );
    }

    public String buildHostedAuthorizeRedirectPath(
            String clientId,
            String redirectUri,
            String responseType,
            String codeChallenge,
            String codeChallengeMethod,
            String state,
            String scope,
            String channel,
            String deviceId,
            String locale
    ) {
        if (isBlank(clientId)) {
            throw new ZongrenBizException(400, "err.client_not_found");
        }
        if (!isBlank(responseType) && !"code".equalsIgnoreCase(responseType.trim())) {
            throw new ZongrenBizException(400, "err.bad_request");
        }
        ClientApp app = clientAppGateway.findByClientId(clientId.trim())
                .filter(a -> "ACTIVE".equalsIgnoreCase(a.getStatus()))
                .orElseThrow(() -> new ZongrenBizException(400, "err.client_not_found"));
        if (!PkcePolicy.isAllowedRedirectUri(redirectUri, app.getRedirectUris())) {
            throw new ZongrenBizException(400, "err.redirect_uri_invalid");
        }
        if (isBlank(codeChallenge)) {
            throw new ZongrenBizException(400, "err.pkce_required");
        }
        String method = isBlank(codeChallengeMethod) ? "S256" : codeChallengeMethod.trim().toUpperCase(Locale.ROOT);
        if (!"S256".equals(method)) {
            throw new ZongrenBizException(400, "err.pkce_required");
        }
        StringBuilder sb = new StringBuilder("/zongren/auth/authorize");
        sb.append("?client_id=").append(urlEnc(app.getClientId()));
        sb.append("&redirect_uri=").append(urlEnc(redirectUri.trim()));
        sb.append("&response_type=code");
        sb.append("&code_challenge=").append(urlEnc(codeChallenge.trim()));
        sb.append("&code_challenge_method=S256");
        if (!isBlank(state)) {
            sb.append("&state=").append(urlEnc(state.trim()));
        }
        if (!isBlank(scope)) {
            sb.append("&scope=").append(urlEnc(scope.trim()));
        }
        if (!isBlank(channel)) {
            sb.append("&channel=").append(urlEnc(channel.trim()));
        }
        if (!isBlank(deviceId)) {
            sb.append("&device_id=").append(urlEnc(deviceId.trim()));
        }
        if (!isBlank(locale)) {
            sb.append("&locale=").append(urlEnc(locale.trim()));
        }
        return sb.toString();
    }

    public CustomerAuthTokenResponse refresh(TokenRefreshRequest request) {
        if (request == null || request.refreshToken() == null || request.refreshToken().isBlank()) {
            throw new ZongrenBizException(401, "err.token_missing");
        }
        Instant now = clock.instant();
        VerifiedCustomerToken verified = customerJwtGateway.verifyRefreshToken(request.refreshToken(), now);
        Customer customer = customerGateway.findById(verified.tenantId(), verified.customerId())
                .orElseThrow(() -> new ZongrenBizException(401, "err.token_invalid"));
        if (!customer.isActive()) {
            multiDeviceSessionStore.removeAllSlots(customer.getTenantId(), customer.getId());
            throw new ZongrenBizException(403, "err.customer_suspended");
        }

        String appCode = ChannelAndDevicePolicy.normalizeAppCode(verified.appCode());
        ClientApp clientApp = clientAppGateway.findFirstByAppCode(customer.getTenantId(), appCode).orElse(null);
        int accessTtl = clientApp != null ? clientApp.getAccessTtlSec() : DEFAULT_ACCESS_TTL_SEC;
        int refreshTtl = clientApp != null ? clientApp.getRefreshTtlSec() : DEFAULT_REFRESH_TTL_SEC;

        String channel = ChannelAndDevicePolicy.normalizeChannel(verified.channel());
        String deviceId = ChannelAndDevicePolicy.normalizeDeviceId(verified.deviceId());
        String slotField = ChannelAndDevicePolicy.buildSlotField(channel, deviceId);

        IssuedTokenPair nextTokens = customerJwtGateway.issueTokenPair(
                customer,
                appCode,
                channel,
                deviceId,
                verified.sessionId(),
                accessTtl,
                refreshTtl,
                now
        );

        MultiDeviceSessionStore.RotateResult rotated = multiDeviceSessionStore.rotateSlot(
                customer.getTenantId(),
                customer.getId(),
                slotField,
                verified.jti(),
                nextTokens.accessJti(),
                nextTokens.refreshJti(),
                now.toString(),
                nextTokens.refreshExpiresAt().toString(),
                now.getEpochSecond(),
                refreshTtl
        );

        if (rotated.status() == MultiDeviceSessionStore.RotateStatus.REPLAY_REVOKED) {
            deviceSessionGateway.revokeBySessionId(verified.sessionId(), "REFRESH_TOKEN_REPLAY", now);
            throw new ZongrenBizException(401, "err.refresh_replay");
        }
        if (rotated.status() == MultiDeviceSessionStore.RotateStatus.NOT_FOUND) {
            deviceSessionGateway.revokeBySessionId(verified.sessionId(), "SESSION_EXPIRED", now);
            throw new ZongrenBizException(401, "err.session_revoked");
        }
        if (rotated.status() == MultiDeviceSessionStore.RotateStatus.GRACE_HIT && rotated.slot() != null) {
            ActiveDeviceSlot currentSlot = rotated.slot();
            currentSlot.setAccessJtiPrev(currentSlot.getAccessJti());
            currentSlot.setAccessPrevExpEpochSec(now.getEpochSecond() + 60L);
            currentSlot.setAccessJti(nextTokens.accessJti());
            currentSlot.setRefreshJti(nextTokens.refreshJti());
            currentSlot.setLastActiveAt(now.toString());
            currentSlot.setRefreshExpiresAt(nextTokens.refreshExpiresAt().toString());
            multiDeviceSessionStore.saveSlot(customer.getTenantId(), customer.getId(), slotField, currentSlot, refreshTtl);
        }

        deviceSessionGateway.touchSession(verified.sessionId(), now, nextTokens.refreshExpiresAt());
        int maxDevices = resolveMaxDevices(customer.getTenantId(), customer.getId(), appCode, clientApp);

        return new CustomerAuthTokenResponse(
                nextTokens.accessToken(),
                nextTokens.refreshToken(),
                "Bearer",
                nextTokens.expiresIn(),
                nextTokens.refreshExpiresIn(),
                verified.sessionId(),
                maxDevices,
                null,
                ZongrenViewAssembler.toProfileView(customer)
        );
    }

    public void logout(CustomerPrincipal principal, LogoutRequest request) {
        Instant now = clock.instant();
        boolean allDevices = request != null && Boolean.TRUE.equals(request.allDevices());

        if (principal != null) {
            if (allDevices) {
                multiDeviceSessionStore.removeAllSlots(principal.tenantId(), principal.customerId());
                deviceSessionGateway.revokeAllByCustomer(principal.tenantId(), principal.customerId(), "CUSTOMER_LOGOUT_ALL", now);
            } else {
                String slotField = ChannelAndDevicePolicy.buildSlotField(principal.channel(), principal.deviceId());
                multiDeviceSessionStore.removeSlot(principal.tenantId(), principal.customerId(), slotField);
                deviceSessionGateway.revokeBySessionId(principal.sessionId(), "CUSTOMER_LOGOUT", now);
            }
            return;
        }

        if (request != null && request.refreshToken() != null && !request.refreshToken().isBlank()) {
            VerifiedCustomerToken verified = customerJwtGateway.verifyRefreshToken(request.refreshToken(), now);
            if (allDevices) {
                multiDeviceSessionStore.removeAllSlots(verified.tenantId(), verified.customerId());
                deviceSessionGateway.revokeAllByCustomer(verified.tenantId(), verified.customerId(), "CUSTOMER_LOGOUT_ALL", now);
            } else {
                String slotField = ChannelAndDevicePolicy.buildSlotField(verified.channel(), verified.deviceId());
                multiDeviceSessionStore.removeSlot(verified.tenantId(), verified.customerId(), slotField);
                deviceSessionGateway.revokeBySessionId(verified.sessionId(), "CUSTOMER_LOGOUT", now);
            }
        }
    }

    public CustomerPrincipal verifyCustomerAccessBearer(String rawToken) {
        Instant now = clock.instant();
        VerifiedCustomerToken verified = customerJwtGateway.verifyAccessToken(rawToken, now);
        String channel = ChannelAndDevicePolicy.normalizeChannel(verified.channel());
        String deviceId = ChannelAndDevicePolicy.normalizeDeviceId(verified.deviceId());
        String slotField = ChannelAndDevicePolicy.buildSlotField(channel, deviceId);

        boolean active = multiDeviceSessionStore.isAccessTokenActive(
                verified.tenantId(),
                verified.customerId(),
                slotField,
                verified.jti(),
                now.getEpochSecond()
        );
        if (!active) {
            throw new ZongrenBizException(401, "err.session_revoked");
        }
        return new CustomerPrincipal(
                verified.tenantId(),
                verified.customerId(),
                verified.email(),
                verified.phoneE164(),
                verified.nickname(),
                verified.eduVerified(),
                verified.appCode(),
                channel,
                deviceId,
                verified.sessionId(),
                verified.jti()
        );
    }

    public boolean isCustomerJwt(String rawToken) {
        return customerJwtGateway.isCustomerJwt(rawToken);
    }

    public OAuth2AuthorizeResponse authorizeOAuth2(CustomerPrincipal principal, OAuth2AuthorizeRequest request) {
        if (principal == null) {
            throw new ZongrenBizException(401, "err.customer_auth_required");
        }
        if (request == null || request.clientId() == null || request.clientId().isBlank()) {
            throw new ZongrenBizException(400, "err.client_not_found");
        }
        ClientApp app = clientAppGateway.findByClientId(request.clientId().trim())
                .filter(a -> "ACTIVE".equalsIgnoreCase(a.getStatus()))
                .orElseThrow(() -> new ZongrenBizException(400, "err.client_not_found"));

        if (!PkcePolicy.isAllowedRedirectUri(request.redirectUri(), app.getRedirectUris())) {
            throw new ZongrenBizException(400, "err.redirect_uri_invalid");
        }
        if (request.codeChallenge() == null || request.codeChallenge().isBlank()) {
            throw new ZongrenBizException(400, "err.pkce_required");
        }
        String method = (request.codeChallengeMethod() == null || request.codeChallengeMethod().isBlank())
                ? "S256"
                : request.codeChallengeMethod().trim().toUpperCase(Locale.ROOT);
        if (!"S256".equals(method)) {
            throw new ZongrenBizException(400, "err.pkce_required");
        }

        Instant now = clock.instant();
        byte[] randomBytes = new byte[32];
        secureRandom.nextBytes(randomBytes);
        String code = "zrc_" + Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);

        String channel = ChannelAndDevicePolicy.normalizeChannel(
                request.channel() != null && !request.channel().isBlank() ? request.channel() : principal.channel()
        );
        String deviceId = ChannelAndDevicePolicy.normalizeDeviceId(
                request.deviceId() != null && !request.deviceId().isBlank() ? request.deviceId() : principal.deviceId()
        );
        String scope = (request.scope() == null || request.scope().isBlank())
                ? "openid profile email"
                : request.scope().trim();

        OAuthAuthorizationCode authCode = OAuthAuthorizationCode.builder()
                .code(code)
                .tenantId(principal.tenantId())
                .customerId(principal.customerId())
                .clientId(app.getClientId())
                .appCode(app.getAppCode())
                .redirectUri(request.redirectUri().trim())
                .codeChallenge(request.codeChallenge().trim())
                .codeChallengeMethod("S256")
                .scope(scope)
                .channel(channel)
                .deviceId(deviceId)
                .deviceName(request.deviceName() == null ? "" : request.deviceName().trim())
                .expiresAt(now.plusSeconds(OAUTH_CODE_TTL_SEC))
                .consumed(false)
                .createdAt(now)
                .build();
        oauthCodeGateway.save(authCode);

        return new OAuth2AuthorizeResponse(code, request.redirectUri().trim(), request.state(), OAUTH_CODE_TTL_SEC);
    }

    public OAuth2TokenResponse exchangeOAuth2Token(OAuth2TokenRequest request, String userAgent, String ipAddress) {
        if (request == null || request.grantType() == null || request.grantType().isBlank()) {
            throw new ZongrenOAuth2Exception(400, "invalid_request", "grant_type is required");
        }
        String grantType = request.grantType().trim();
        if ("authorization_code".equals(grantType)) {
            return exchangeAuthorizationCode(request, userAgent, ipAddress);
        }
        if ("refresh_token".equals(grantType)) {
            return exchangeRefreshToken(request);
        }
        throw new ZongrenOAuth2Exception(400, "unsupported_grant_type", "Unsupported grant_type: " + grantType);
    }

    private OAuth2TokenResponse exchangeAuthorizationCode(OAuth2TokenRequest request, String userAgent, String ipAddress) {
        if (request.code() == null || request.code().isBlank()
                || request.codeVerifier() == null || request.codeVerifier().isBlank()) {
            throw new ZongrenOAuth2Exception(400, "invalid_request", "code and code_verifier are required");
        }
        Instant now = clock.instant();
        OAuthAuthorizationCode authCode = oauthCodeGateway.consumeValidCode(request.code(), now)
                .orElseThrow(() -> new ZongrenOAuth2Exception(400, "invalid_grant", "Authorization code is invalid, expired, or already used"));

        if (request.clientId() != null && !request.clientId().isBlank()
                && !authCode.getClientId().equals(request.clientId().trim())) {
            throw new ZongrenOAuth2Exception(400, "invalid_client", "client_id does not match authorization code");
        }
        if (request.redirectUri() != null && !request.redirectUri().isBlank()
                && !authCode.getRedirectUri().equals(request.redirectUri().trim())) {
            throw new ZongrenOAuth2Exception(400, "invalid_grant", "redirect_uri does not match authorization code");
        }
        if (!PkcePolicy.verifyS256Challenge(request.codeVerifier().trim(), authCode.getCodeChallenge())) {
            throw new ZongrenOAuth2Exception(400, "invalid_grant", "PKCE S256 code_verifier verification failed");
        }

        Customer customer = customerGateway.findById(authCode.getTenantId(), authCode.getCustomerId())
                .orElseThrow(() -> new ZongrenOAuth2Exception(400, "invalid_grant", "Customer account no longer exists"));
        if (!customer.isActive()) {
            throw new ZongrenOAuth2Exception(403, "invalid_grant", "Customer account is suspended");
        }

        CustomerAuthTokenResponse issued = issueDeviceSessionAndTokens(
                customer,
                authCode.getAppCode(),
                authCode.getChannel(),
                authCode.getDeviceId(),
                authCode.getDeviceName(),
                userAgent,
                ipAddress,
                now
        );

        return new OAuth2TokenResponse(
                issued.accessToken(),
                issued.refreshToken(),
                "Bearer",
                issued.expiresIn(),
                issued.refreshExpiresIn(),
                authCode.getScope(),
                customer.getId(),
                customer.isEduVerified(),
                issued.sessionId()
        );
    }

    private OAuth2TokenResponse exchangeRefreshToken(OAuth2TokenRequest request) {
        if (request.refreshToken() == null || request.refreshToken().isBlank()) {
            throw new ZongrenOAuth2Exception(400, "invalid_request", "refresh_token is required");
        }
        try {
            CustomerAuthTokenResponse refreshed = refresh(new TokenRefreshRequest(request.refreshToken()));
            return new OAuth2TokenResponse(
                    refreshed.accessToken(),
                    refreshed.refreshToken(),
                    "Bearer",
                    refreshed.expiresIn(),
                    refreshed.refreshExpiresIn(),
                    "openid profile email",
                    refreshed.customer().id(),
                    refreshed.customer().eduVerified(),
                    refreshed.sessionId()
            );
        } catch (ZongrenBizException ex) {
            throw new ZongrenOAuth2Exception(400, "invalid_grant", ex.getMessage());
        }
    }

    public Map<String, Object> getPublicJwks() {
        return customerJwtGateway.getPublicJwks();
    }

    public Map<String, Object> getOpenIdConfiguration(String publicBaseUrl) {
        return customerJwtGateway.getOpenIdConfiguration(publicBaseUrl);
    }

    private Customer createNewCustomerWithIdentities(
            long tenantId,
            AcademicEmailClassifier.EmailClassification classification,
            String passwordHash,
            String nickname,
            String locale,
            String appCode,
            String registerSource,
            Instant now
    ) {
        String customerNo = generateCustomerNo();
        Customer created = customerGateway.create(Customer.builder()
                .tenantId(tenantId)
                .customerNo(customerNo)
                .email(classification.normalizedEmail())
                .passwordHash(passwordHash)
                .nickname(nickname)
                .avatarUrl("")
                .locale(locale)
                .eduVerified(classification.academic())
                .eduDomain(classification.academic() ? classification.domain() : "")
                .registerAppCode(appCode)
                .registerSource(registerSource)
                .status("ACTIVE")
                .lastLoginAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build());

        recordVerifiedEmailIdentities(tenantId, created.getId(), classification, now);
        return created;
    }

    private Customer createNewMobileCustomer(
            long tenantId,
            String phoneE164,
            String passwordHash,
            String nickname,
            String locale,
            String appCode,
            Instant now
    ) {
        String customerNo = generateCustomerNo();
        Customer created = customerGateway.create(Customer.builder()
                .tenantId(tenantId)
                .customerNo(customerNo)
                .email(null)
                .phoneE164(phoneE164)
                .phoneVerified(true)
                .passwordHash(passwordHash)
                .nickname(nickname)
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
        recordVerifiedMobileIdentity(tenantId, created.getId(), phoneE164, now);
        return created;
    }

    private void recordVerifiedMobileIdentity(long tenantId, long customerId, String phoneE164, Instant now) {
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

    private void recordVerifiedEmailIdentities(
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

    private CustomerAuthTokenResponse issueDeviceSessionAndTokens(
            Customer customer,
            String rawAppCode,
            String rawChannel,
            String rawDeviceId,
            String rawDeviceName,
            String userAgent,
            String ipAddress,
            Instant now
    ) {
        long tenantId = customer.getTenantId() != null ? customer.getTenantId() : 1L;
        String appCode = ChannelAndDevicePolicy.normalizeAppCode(rawAppCode);
        String channel = ChannelAndDevicePolicy.normalizeChannel(rawChannel);
        String deviceId = ChannelAndDevicePolicy.normalizeDeviceId(rawDeviceId);
        String slotField = ChannelAndDevicePolicy.buildSlotField(channel, deviceId);

        ClientApp clientApp = clientAppGateway.findFirstByAppCode(tenantId, appCode).orElse(null);
        int accessTtl = clientApp != null ? clientApp.getAccessTtlSec() : DEFAULT_ACCESS_TTL_SEC;
        int refreshTtl = clientApp != null ? clientApp.getRefreshTtlSec() : DEFAULT_REFRESH_TTL_SEC;
        int maxOnlineDevices = resolveMaxDevices(tenantId, customer.getId(), appCode, clientApp);

        Map<String, ActiveDeviceSlot> existingSlots = multiDeviceSessionStore.listActiveSlots(
                tenantId, customer.getId(), now.getEpochSecond()
        );
        List<Map.Entry<String, ActiveDeviceSlot>> toEvict = ChannelAndDevicePolicy.selectSlotsToEvict(
                existingSlots, slotField, maxOnlineDevices
        );

        List<String> evictedDevices = new ArrayList<>();
        for (Map.Entry<String, ActiveDeviceSlot> victim : toEvict) {
            multiDeviceSessionStore.removeSlot(tenantId, customer.getId(), victim.getKey());
            ActiveDeviceSlot victimSlot = victim.getValue();
            if (victimSlot.getSessionId() != null && !victimSlot.getSessionId().isBlank()) {
                deviceSessionGateway.revokeBySessionId(victimSlot.getSessionId(), "DEVICE_LIMIT_EXCEEDED", now);
            }
            deviceSessionGateway.revokeActiveByCustomerAndSlot(
                    tenantId, customer.getId(), victimSlot.getChannel(), victimSlot.getDeviceId(), null, "DEVICE_LIMIT_EXCEEDED", now
            );
            evictedDevices.add(victim.getKey());
        }

        String sessionId = UUID.randomUUID().toString();
        deviceSessionGateway.revokeActiveByCustomerAndSlot(
                tenantId, customer.getId(), channel, deviceId, sessionId, "REPLACED_SAME_DEVICE", now
        );

        IssuedTokenPair tokenPair = customerJwtGateway.issueTokenPair(
                customer, appCode, channel, deviceId, sessionId, accessTtl, refreshTtl, now
        );

        String deviceName = (rawDeviceName != null && !rawDeviceName.isBlank())
                ? rawDeviceName.trim()
                : (channel + "-" + deviceId);
        String platform = extractPlatform(userAgent);
        String safeIp = ipAddress == null ? "" : ipAddress.trim();

        ActiveDeviceSlot slot = ActiveDeviceSlot.builder()
                .sessionId(sessionId)
                .accessJti(tokenPair.accessJti())
                .refreshJti(tokenPair.refreshJti())
                .appCode(appCode)
                .channel(channel)
                .deviceId(deviceId)
                .deviceName(deviceName)
                .platform(platform)
                .ip(safeIp)
                .loginAt(now.toString())
                .lastActiveAt(now.toString())
                .refreshExpiresAt(tokenPair.refreshExpiresAt().toString())
                .build();
        multiDeviceSessionStore.saveSlot(tenantId, customer.getId(), slotField, slot, refreshTtl);

        String sessionContact = !isBlank(customer.getEmail())
                ? customer.getEmail()
                : (!isBlank(customer.getPhoneE164()) ? customer.getPhoneE164() : "");
        deviceSessionGateway.create(DeviceSession.builder()
                .sessionId(sessionId)
                .tenantId(tenantId)
                .customerId(customer.getId())
                .email(sessionContact)
                .appCode(appCode)
                .channel(channel)
                .deviceId(deviceId)
                .deviceName(deviceName)
                .platform(platform)
                .ipAddress(safeIp)
                .loginAt(now)
                .lastActiveAt(now)
                .expiresAt(tokenPair.refreshExpiresAt())
                .revoked(false)
                .revokedReason("")
                .build());

        return new CustomerAuthTokenResponse(
                tokenPair.accessToken(),
                tokenPair.refreshToken(),
                "Bearer",
                tokenPair.expiresIn(),
                tokenPair.refreshExpiresIn(),
                sessionId,
                maxOnlineDevices,
                evictedDevices.isEmpty() ? null : evictedDevices,
                ZongrenViewAssembler.toProfileView(customer)
        );
    }

    private int resolveMaxDevices(long tenantId, long customerId, String appCode, ClientApp clientApp) {
        int defaultMax = clientApp != null ? clientApp.getDefaultMaxDevices() : DEFAULT_MAX_DEVICES;
        return boduEntitlementGateway.resolveMaxOnlineDevices(tenantId, customerId, appCode, defaultMax);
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

    private static long resolveTenantId(Long requestedTenantId) {
        return requestedTenantId != null && requestedTenantId > 0L ? requestedTenantId : 1L;
    }

    private static String resolveOtpChannel(String rawChannel, String email, String phone) {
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

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (!isBlank(v)) {
                return v.trim();
            }
        }
        return null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String urlEnc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String extractPlatform(String userAgent) {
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
