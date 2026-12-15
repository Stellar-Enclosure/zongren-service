package top.egon.cola.tianshi.zongren.facade.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SendOtpResponse(
        String email,
        String purpose,
        int expiresIn,
        int cooldownSec,
        boolean isEduEmail,
        String eduDomain,
        String debugOtpCode
) {
}
