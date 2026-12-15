package top.egon.cola.tianshi.zongren.facade.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record OAuth2TokenResponse(
        @JsonProperty("access_token") String accessToken,
        @JsonProperty("refresh_token") String refreshToken,
        @JsonProperty("token_type") String tokenType,
        @JsonProperty("expires_in") long expiresIn,
        @JsonProperty("refresh_expires_in") long refreshExpiresIn,
        String scope,
        @JsonProperty("customer_id") Long customerId,
        @JsonProperty("edu_verified") boolean eduVerified,
        @JsonProperty("session_id") String sessionId
) {
}
