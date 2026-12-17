package top.egon.cola.tianshi.zongren.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import top.egon.cola.tianshi.zongren.application.ZongrenAuthApplicationService;
import top.egon.cola.tianshi.zongren.application.ZongrenCustomerApplicationService;
import top.egon.cola.tianshi.zongren.common.ZongrenApiResponse;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.common.ZongrenI18n;
import top.egon.cola.tianshi.zongren.facade.dto.BindEmailRequest;
import top.egon.cola.tianshi.zongren.facade.dto.BindPhoneRequest;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerAuthTokenResponse;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerDeviceView;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerLoginOtpRequest;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerLoginPasswordRequest;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerPrincipal;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerProfileView;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerRegisterRequest;
import top.egon.cola.tianshi.zongren.facade.dto.LogoutRequest;
import top.egon.cola.tianshi.zongren.facade.dto.PublicClientMetaView;
import top.egon.cola.tianshi.zongren.facade.dto.ResetPasswordRequest;
import top.egon.cola.tianshi.zongren.facade.dto.SendOtpRequest;
import top.egon.cola.tianshi.zongren.facade.dto.SendOtpResponse;
import top.egon.cola.tianshi.zongren.facade.dto.TokenRefreshRequest;
import top.egon.cola.tianshi.zongren.facade.dto.UpdateCustomerProfileRequest;

import java.util.List;

@RestController
@RequestMapping("/api/v1/zongren/app")
@RequiredArgsConstructor
public class ZongrenAppController {

    private final ZongrenAuthApplicationService authService;
    private final ZongrenCustomerApplicationService customerService;

    @PostMapping("/auth/send-otp")
    public ZongrenApiResponse<SendOtpResponse> sendOtp(
            @RequestBody SendOtpRequest request,
            HttpServletRequest servletRequest
    ) {
        SendOtpResponse data = authService.sendOtp(request);
        String msgKey = "SMS".equalsIgnoreCase(data.channel()) ? "msg.otp_sent_sms" : "msg.otp_sent";
        return localizedOk(servletRequest, msgKey, data);
    }

    @PostMapping("/auth/reset-password")
    public ZongrenApiResponse<Void> resetPassword(
            @RequestBody ResetPasswordRequest request,
            HttpServletRequest servletRequest
    ) {
        authService.resetPassword(request);
        return localizedOk(servletRequest, "msg.password_reset", null);
    }

    @GetMapping("/auth/client-meta")
    public ZongrenApiResponse<PublicClientMetaView> getClientMeta(
            @RequestParam(value = "clientId", required = false) String clientId,
            @RequestParam(value = "client_id", required = false) String snakeClientId,
            HttpServletRequest servletRequest
    ) {
        String effectiveClientId = (clientId != null && !clientId.isBlank()) ? clientId : snakeClientId;
        return localizedOk(servletRequest, "msg.ok", authService.getPublicClientMeta(effectiveClientId));
    }

    @PostMapping("/auth/register")
    public ZongrenApiResponse<CustomerAuthTokenResponse> register(
            @RequestBody CustomerRegisterRequest request,
            HttpServletRequest servletRequest
    ) {
        CustomerAuthTokenResponse data = authService.register(
                request,
                servletRequest.getHeader(HttpHeaders.USER_AGENT),
                extractClientIp(servletRequest)
        );
        return localizedOk(servletRequest, "msg.registered", data);
    }

    @PostMapping("/auth/login-otp")
    public ZongrenApiResponse<CustomerAuthTokenResponse> loginOtp(
            @RequestBody CustomerLoginOtpRequest request,
            HttpServletRequest servletRequest
    ) {
        CustomerAuthTokenResponse data = authService.loginWithOtp(
                request,
                servletRequest.getHeader(HttpHeaders.USER_AGENT),
                extractClientIp(servletRequest)
        );
        return localizedOk(servletRequest, "msg.logged_in", data);
    }

    @PostMapping("/auth/login")
    public ZongrenApiResponse<CustomerAuthTokenResponse> loginPassword(
            @RequestBody CustomerLoginPasswordRequest request,
            HttpServletRequest servletRequest
    ) {
        CustomerAuthTokenResponse data = authService.loginWithPassword(
                request,
                servletRequest.getHeader(HttpHeaders.USER_AGENT),
                extractClientIp(servletRequest)
        );
        return localizedOk(servletRequest, "msg.logged_in", data);
    }

    @PostMapping("/auth/refresh")
    public ZongrenApiResponse<CustomerAuthTokenResponse> refresh(
            @RequestBody TokenRefreshRequest request,
            HttpServletRequest servletRequest
    ) {
        CustomerAuthTokenResponse data = authService.refresh(request);
        return localizedOk(servletRequest, "msg.refreshed", data);
    }

    @PostMapping("/auth/logout")
    public ZongrenApiResponse<Void> logout(
            @RequestBody(required = false) LogoutRequest request,
            Authentication authentication,
            HttpServletRequest servletRequest
    ) {
        CustomerPrincipal principal = (authentication != null && authentication.getPrincipal() instanceof CustomerPrincipal cp)
                ? cp
                : null;
        authService.logout(principal, request);
        return localizedOk(servletRequest, "msg.logged_out", null);
    }

    @GetMapping("/me")
    public ZongrenApiResponse<CustomerProfileView> getMe(
            Authentication authentication,
            HttpServletRequest servletRequest
    ) {
        CustomerPrincipal principal = requireCustomer(authentication);
        return localizedOk(servletRequest, "msg.ok", customerService.getMyProfile(principal));
    }

    @PatchMapping("/me")
    public ZongrenApiResponse<CustomerProfileView> updateMe(
            @RequestBody UpdateCustomerProfileRequest request,
            Authentication authentication,
            HttpServletRequest servletRequest
    ) {
        CustomerPrincipal principal = requireCustomer(authentication);
        return localizedOk(servletRequest, "msg.profile_updated", customerService.updateMyProfile(principal, request));
    }

    @PostMapping("/me/bind-phone")
    public ZongrenApiResponse<CustomerProfileView> bindPhone(
            @RequestBody BindPhoneRequest request,
            Authentication authentication,
            HttpServletRequest servletRequest
    ) {
        CustomerPrincipal principal = requireCustomer(authentication);
        return localizedOk(servletRequest, "msg.phone_bound", customerService.bindPhone(principal, request));
    }

    @PostMapping("/me/bind-email")
    public ZongrenApiResponse<CustomerProfileView> bindEmail(
            @RequestBody BindEmailRequest request,
            Authentication authentication,
            HttpServletRequest servletRequest
    ) {
        CustomerPrincipal principal = requireCustomer(authentication);
        return localizedOk(servletRequest, "msg.email_bound", customerService.bindEmail(principal, request));
    }

    @GetMapping("/me/devices")
    public ZongrenApiResponse<List<CustomerDeviceView>> listMyDevices(
            Authentication authentication,
            HttpServletRequest servletRequest
    ) {
        CustomerPrincipal principal = requireCustomer(authentication);
        return localizedOk(servletRequest, "msg.ok", customerService.listMyDevices(principal));
    }

    @DeleteMapping("/me/devices/{deviceId}")
    public ZongrenApiResponse<Void> kickMyDevice(
            @PathVariable("deviceId") String deviceId,
            Authentication authentication,
            HttpServletRequest servletRequest
    ) {
        CustomerPrincipal principal = requireCustomer(authentication);
        customerService.kickMyDevice(principal, deviceId);
        return localizedOk(servletRequest, "msg.device_revoked", null);
    }

    static CustomerPrincipal requireCustomer(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof CustomerPrincipal cp) {
            return cp;
        }
        throw new ZongrenBizException(401, "err.customer_auth_required");
    }

    static <T> ZongrenApiResponse<T> localizedOk(HttpServletRequest req, String key, T data) {
        String lang = req.getHeader(HttpHeaders.ACCEPT_LANGUAGE);
        return ZongrenApiResponse.ok(ZongrenI18n.translate(lang, key), data);
    }

    static String extractClientIp(HttpServletRequest req) {
        String forwarded = req.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        String realIp = req.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return req.getRemoteAddr() == null ? "" : req.getRemoteAddr();
    }
}
