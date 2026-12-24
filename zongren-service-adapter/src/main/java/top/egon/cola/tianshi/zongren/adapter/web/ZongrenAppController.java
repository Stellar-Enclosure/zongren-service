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
import org.springframework.web.bind.annotation.RestController;
import top.egon.cola.tianshi.zongren.application.ZongrenCustomerApplicationService;
import top.egon.cola.tianshi.zongren.common.ZongrenApiResponse;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.common.ZongrenI18n;
import top.egon.cola.tianshi.zongren.facade.dto.BindEmailRequest;
import top.egon.cola.tianshi.zongren.facade.dto.BindPhoneRequest;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerDeviceView;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerPrincipal;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerProfileView;
import top.egon.cola.tianshi.zongren.facade.dto.SendOtpRequest;
import top.egon.cola.tianshi.zongren.facade.dto.SendOtpResponse;
import top.egon.cola.tianshi.zongren.facade.dto.UpdateCustomerProfileRequest;

import java.util.List;

@RestController
@RequestMapping("/api/v1/zongren/app")
@RequiredArgsConstructor
public class ZongrenAppController {

    private final ZongrenCustomerApplicationService customerService;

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

    @PostMapping("/me/send-otp")
    public ZongrenApiResponse<SendOtpResponse> sendMyBindingOtp(
            @RequestBody SendOtpRequest request,
            Authentication authentication,
            HttpServletRequest servletRequest
    ) {
        CustomerPrincipal principal = requireCustomer(authentication);
        SendOtpResponse data = customerService.sendMyBindingOtp(principal, request);
        String msgKey = "SMS".equalsIgnoreCase(data.channel()) ? "msg.otp_sent_sms" : "msg.otp_sent";
        return localizedOk(servletRequest, msgKey, data);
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

    @DeleteMapping("/me/devices/{sessionId}")
    public ZongrenApiResponse<Void> kickMyDevice(
            @PathVariable("sessionId") String sessionId,
            Authentication authentication,
            HttpServletRequest servletRequest
    ) {
        CustomerPrincipal principal = requireCustomer(authentication);
        customerService.kickMyDevice(principal, sessionId);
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
}
