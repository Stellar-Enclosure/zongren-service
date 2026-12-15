package top.egon.cola.tianshi.zongren.facade.dto;

public record OAuth2TokenRequest(
        String grantType,
        String code,
        String redirectUri,
        String clientId,
        String codeVerifier,
        String refreshToken
) {
}
