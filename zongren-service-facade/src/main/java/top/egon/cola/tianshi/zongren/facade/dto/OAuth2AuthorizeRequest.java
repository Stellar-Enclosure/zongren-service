package top.egon.cola.tianshi.zongren.facade.dto;

public record OAuth2AuthorizeRequest(
        String clientId,
        String redirectUri,
        String codeChallenge,
        String codeChallengeMethod,
        String scope,
        String state,
        String channel,
        String deviceId,
        String deviceName
) {
}
