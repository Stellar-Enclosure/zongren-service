package top.egon.cola.tianshi.zongren.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScope;
import top.egon.cola.tianshi.zongren.application.ZongrenAdminApplicationService;
import top.egon.cola.tianshi.zongren.common.ZongrenApiResponse;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.common.ZongrenPageData;
import top.egon.cola.tianshi.zongren.facade.dto.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/zongren/admin")
@RequiredArgsConstructor
public class ZongrenAdminController {

    private final ZongrenAdminApplicationService adminService;

    @GetMapping("/overview")
    @TianquanDataScope(menu = "zongren.page.overview")
    public ZongrenApiResponse<AdminOverviewView> overview(
            @RequestParam(defaultValue = "14") Integer days,
            Authentication auth,
            HttpServletRequest req
    ) {
        return ZongrenAppController.localizedOk(req, "msg.ok", adminService.getOverview(tenantOf(auth), days));
    }

    @GetMapping("/customers")
    @TianquanDataScope(menu = "zongren.page.customers")
    public ZongrenApiResponse<ZongrenPageData<CustomerProfileView>> customers(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Boolean eduVerified,
            @RequestParam(required = false) String appCode,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "50") int pageSize,
            Authentication auth,
            HttpServletRequest req
    ) {
        var page = adminService.queryCustomers(tenantOf(auth), keyword, status, eduVerified, appCode, pageNo, pageSize);
        return ZongrenAppController.localizedOk(req, "msg.ok", page);
    }

    @GetMapping("/customers/{id}")
    @TianquanDataScope(menu = "zongren.page.customers")
    public ZongrenApiResponse<AdminCustomerDetailView> customerDetail(
            @PathVariable("id") long id,
            Authentication auth,
            HttpServletRequest req
    ) {
        return ZongrenAppController.localizedOk(req, "msg.ok", adminService.getCustomerDetail(tenantOf(auth), id));
    }

    @RequestMapping(value = "/customers/{id}/status", method = {RequestMethod.PATCH, RequestMethod.POST})
    @TianquanDataScope(
            menu = "zongren.page.customers",
            action = "zongren:customer:status",
            mode = TianquanDataScope.Mode.WRITE
    )
    public ZongrenApiResponse<CustomerProfileView> changeStatus(
            @PathVariable("id") long id,
            @RequestBody UpdateCustomerStatusRequest body,
            Authentication auth,
            HttpServletRequest req
    ) {
        var updated = adminService.updateCustomerStatus(tenantOf(auth), id, body);
        return ZongrenAppController.localizedOk(req, "msg.status_updated", updated);
    }

    @GetMapping("/client-apps")
    @TianquanDataScope(menu = "zongren.page.clients")
    public ZongrenApiResponse<List<ClientAppView>> listClientApps(Authentication auth, HttpServletRequest req) {
        return ZongrenAppController.localizedOk(req, "msg.ok", adminService.listClientApps(tenantOf(auth)));
    }

    @PostMapping("/client-apps")
    @TianquanDataScope(
            menu = "zongren.page.clients",
            action = "zongren:client:write",
            mode = TianquanDataScope.Mode.WRITE
    )
    public ZongrenApiResponse<ClientAppView> createClientApp(
            @RequestBody SaveClientAppRequest body,
            Authentication auth,
            HttpServletRequest req
    ) {
        return ZongrenAppController.localizedOk(req, "msg.client_saved", adminService.createClientApp(tenantOf(auth), body));
    }

    @PutMapping("/client-apps/{id}")
    @TianquanDataScope(
            menu = "zongren.page.clients",
            action = "zongren:client:write",
            mode = TianquanDataScope.Mode.WRITE
    )
    public ZongrenApiResponse<ClientAppView> updateClientApp(
            @PathVariable("id") long id,
            @RequestBody SaveClientAppRequest body,
            Authentication auth,
            HttpServletRequest req
    ) {
        return ZongrenAppController.localizedOk(req, "msg.client_saved", adminService.updateClientApp(tenantOf(auth), id, body));
    }

    @GetMapping("/sessions")
    @TianquanDataScope(menu = "zongren.page.sessions")
    public ZongrenApiResponse<List<AdminSessionView>> listSessions(
            @RequestParam(required = false) String email,
            @RequestParam(required = false) String appCode,
            @RequestParam(defaultValue = "false") boolean activeOnly,
            Authentication auth,
            HttpServletRequest req
    ) {
        var list = adminService.listSessions(tenantOf(auth), email, appCode, activeOnly);
        return ZongrenAppController.localizedOk(req, "msg.ok", list);
    }

    @PostMapping("/sessions/{sessionId}/revoke")
    @TianquanDataScope(
            menu = "zongren.page.sessions",
            action = "zongren:session:revoke",
            mode = TianquanDataScope.Mode.WRITE
    )
    public ZongrenApiResponse<Void> revokeSession(
            @PathVariable("sessionId") String sessionId,
            @RequestParam(value = "customerId", required = false) Long customerId,
            Authentication auth,
            HttpServletRequest req
    ) {
        adminService.revokeSession(tenantOf(auth), sessionId, customerId);
        return ZongrenAppController.localizedOk(req, "msg.session_revoked", null);
    }

    static long tenantOf(Authentication auth) {
        if (auth != null && auth.getPrincipal() instanceof AdminActorPrincipal actor) {
            return actor.resolvedTenantId();
        }
        throw new ZongrenBizException(401, "err.staff_auth_required");
    }
}
