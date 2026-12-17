package top.egon.cola.tianshi.zongren.facade.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SendOtpResponse(
        String channel,
        String destination,
        String email,
        String purpose,
        int expiresIn,
        int cooldownSec,
        boolean isEduEmail,
        String eduDomain,
        String deliveryStatus,
        boolean sandboxed,
        String debugOtpCode
) {
}
