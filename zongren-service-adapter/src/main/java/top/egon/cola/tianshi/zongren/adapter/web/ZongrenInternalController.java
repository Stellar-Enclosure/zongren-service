package top.egon.cola.tianshi.zongren.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import top.egon.cola.tianshi.zongren.application.ZongrenAdminApplicationService;
import top.egon.cola.tianshi.zongren.application.ZongrenInternalCustomerApplicationService;
import top.egon.cola.tianshi.zongren.common.ZongrenApiResponse;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.facade.dto.AdminActorPrincipal;
import top.egon.cola.tianshi.zongren.facade.dto.BatchCustomerQueryRequest;
import top.egon.cola.tianshi.zongren.facade.dto.InternalAuthenticateOtpRequest;
import top.egon.cola.tianshi.zongren.facade.dto.InternalCustomerAuthView;
import top.egon.cola.tianshi.zongren.facade.dto.InternalCustomerSummaryView;
import top.egon.cola.tianshi.zongren.facade.dto.InternalRegisterCustomerRequest;
import top.egon.cola.tianshi.zongren.facade.dto.InternalResetPasswordRequest;
import top.egon.cola.tianshi.zongren.facade.dto.InternalVerifyPasswordRequest;
import top.egon.cola.tianshi.zongren.facade.dto.TokenIntrospectRequest;
import top.egon.cola.tianshi.zongren.facade.dto.TokenIntrospectView;

import java.util.List;

@RestController
@RequestMapping("/api/v1/zongren/internal")
@RequiredArgsConstructor
public class ZongrenInternalController {

    private final ZongrenAdminApplicationService adminService;
    private final ZongrenInternalCustomerApplicationService internalCustomerService;

    @PostMapping("/customers/authenticate-otp")
    public ZongrenApiResponse<InternalCustomerAuthView> authenticateOtp(
            @RequestBody InternalAuthenticateOtpRequest request,
            Authentication auth,
            HttpServletRequest req
    ) {
        AdminActorPrincipal actor = requireInternalActor(auth);
        InternalCustomerAuthView view = internalCustomerService.authenticateOtp(actor.resolvedTenantId(), request);
        return ZongrenAppController.localizedOk(req, "msg.ok", view);
    }

    @PostMapping("/customers/register")
    public ZongrenApiResponse<InternalCustomerAuthView> registerCustomer(
            @RequestBody InternalRegisterCustomerRequest request,
            Authentication auth,
            HttpServletRequest req
    ) {
        AdminActorPrincipal actor = requireInternalActor(auth);
        InternalCustomerAuthView view = internalCustomerService.register(actor.resolvedTenantId(), request);
        return ZongrenAppController.localizedOk(req, "msg.ok", view);
    }

    @PostMapping("/customers/verify-password")
    public ZongrenApiResponse<InternalCustomerAuthView> verifyPassword(
            @RequestBody InternalVerifyPasswordRequest request,
            Authentication auth,
            HttpServletRequest req
    ) {
        AdminActorPrincipal actor = requireInternalActor(auth);
        InternalCustomerAuthView view = internalCustomerService.verifyPassword(actor.resolvedTenantId(), request);
        return ZongrenAppController.localizedOk(req, "msg.ok", view);
    }

    @PostMapping("/customers/reset-password")
    public ZongrenApiResponse<Void> resetPassword(
            @RequestBody InternalResetPasswordRequest request,
            Authentication auth
    ) {
        AdminActorPrincipal actor = requireInternalActor(auth);
        internalCustomerService.resetPassword(actor.resolvedTenantId(), request);
        return ZongrenApiResponse.ok(null);
    }

    @GetMapping("/customers/{id}")
    public ZongrenApiResponse<InternalCustomerSummaryView> customerSummary(
            @PathVariable("id") long id,
            @RequestParam(value = "tenantId", required = false) Long tenantId,
            Authentication auth,
            HttpServletRequest req
    ) {
        AdminActorPrincipal actor = requireInternalActor(auth);
        long effTenantId = (tenantId != null && tenantId > 0L) ? tenantId : actor.resolvedTenantId();
        var summary = adminService.getInternalCustomerSummary(effTenantId, id);
        return ZongrenAppController.localizedOk(req, "msg.ok", summary);
    }

    @PostMapping("/tokens/introspect")
    public ZongrenApiResponse<TokenIntrospectView> introspectToken(
            @RequestBody(required = false) TokenIntrospectRequest request,
            Authentication auth,
            HttpServletRequest req
    ) {
        requireInternalActor(auth);
        String rawToken = request == null ? null : request.token();
        return ZongrenAppController.localizedOk(req, "msg.ok", adminService.introspectCustomerToken(rawToken));
    }

    @PostMapping("/customers/batch-query")
    public ZongrenApiResponse<List<InternalCustomerSummaryView>> batchQueryCustomers(
            @RequestBody(required = false) BatchCustomerQueryRequest request,
            Authentication auth,
            HttpServletRequest req
    ) {
        AdminActorPrincipal actor = requireInternalActor(auth);
        long effTenantId = (request != null && request.tenantId() != null && request.tenantId() > 0L)
                ? request.tenantId()
                : actor.resolvedTenantId();
        List<Long> ids = request == null ? List.of() : request.customerIds();
        return ZongrenAppController.localizedOk(req, "msg.ok", adminService.batchGetInternalCustomerSummaries(effTenantId, ids));
    }

    private static AdminActorPrincipal requireInternalActor(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof AdminActorPrincipal actor)) {
            throw new ZongrenBizException(401, "err.internal_auth_required");
        }
        return actor;
    }
}
