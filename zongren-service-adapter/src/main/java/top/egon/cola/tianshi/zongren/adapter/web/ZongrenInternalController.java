package top.egon.cola.tianshi.zongren.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import top.egon.cola.tianshi.zongren.application.ZongrenAdminApplicationService;
import top.egon.cola.tianshi.zongren.common.ZongrenApiResponse;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.facade.dto.AdminActorPrincipal;
import top.egon.cola.tianshi.zongren.facade.dto.InternalCustomerSummaryView;

@RestController
@RequestMapping("/api/v1/zongren/internal")
@RequiredArgsConstructor
public class ZongrenInternalController {

    private final ZongrenAdminApplicationService adminService;

    @GetMapping("/customers/{id}")
    public ZongrenApiResponse<InternalCustomerSummaryView> customerSummary(
            @PathVariable("id") long id,
            @RequestParam(value = "tenantId", required = false) Long tenantId,
            Authentication auth,
            HttpServletRequest req
    ) {
        if (auth == null || !(auth.getPrincipal() instanceof AdminActorPrincipal actor)) {
            throw new ZongrenBizException(401, "err.internal_auth_required");
        }
        long effTenantId = (tenantId != null && tenantId > 0L) ? tenantId : actor.resolvedTenantId();
        var summary = adminService.getInternalCustomerSummary(effTenantId, id);
        return ZongrenAppController.localizedOk(req, "msg.ok", summary);
    }
}
