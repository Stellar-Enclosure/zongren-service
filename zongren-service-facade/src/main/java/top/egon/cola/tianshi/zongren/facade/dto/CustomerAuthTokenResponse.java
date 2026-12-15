package top.egon.cola.tianshi.zongren.facade.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CustomerAuthTokenResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn,
        long refreshExpiresIn,
        String sessionId,
        int maxOnlineDevices,
        List<String> evictedDevices,
        CustomerProfileView customer
) {
}
