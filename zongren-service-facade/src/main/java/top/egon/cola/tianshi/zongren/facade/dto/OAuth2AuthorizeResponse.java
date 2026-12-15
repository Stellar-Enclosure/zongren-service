package top.egon.cola.tianshi.zongren.facade.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record OAuth2AuthorizeResponse(
        String code,
        String redirectUri,
        String state,
        long expiresIn
) {
}
