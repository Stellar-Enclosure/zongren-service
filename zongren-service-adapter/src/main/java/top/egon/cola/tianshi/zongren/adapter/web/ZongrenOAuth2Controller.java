package top.egon.cola.tianshi.zongren.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import top.egon.cola.tianshi.zongren.application.ZongrenAuthApplicationService;
import top.egon.cola.tianshi.zongren.common.ZongrenOAuth2Exception;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerPrincipal;
import top.egon.cola.tianshi.zongren.facade.dto.OAuth2AuthorizeRequest;
import top.egon.cola.tianshi.zongren.facade.dto.OAuth2AuthorizeResponse;
import top.egon.cola.tianshi.zongren.facade.dto.OAuth2TokenRequest;
import top.egon.cola.tianshi.zongren.facade.dto.OAuth2TokenResponse;

import java.net.URI;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class ZongrenOAuth2Controller {

    private final ZongrenAuthApplicationService authService;
    private final ObjectMapper objectMapper;

    @GetMapping({
            "/.well-known/jwks.json",
            "/oauth2/jwks",
            "/api/v1/zongren/app/auth/jwks"
    })
    public Map<String, Object> jwks() {
        return authService.getPublicJwks();
    }

    @GetMapping("/.well-known/openid-configuration")
    public Map<String, Object> openIdConfiguration(HttpServletRequest request) {
        String proto = firstHeaderOrDefault(request, "X-Forwarded-Proto", request.getScheme());
        String host = firstHeaderOrDefault(request, "X-Forwarded-Host", request.getHeader(HttpHeaders.HOST));
        String baseUrl = (host == null || host.isBlank()) ? "" : (proto + "://" + host);
        return authService.getOpenIdConfiguration(baseUrl);
    }

    @GetMapping("/oauth2/authorize")
    public ResponseEntity<Void> authorizeBrowserRedirect(
            @RequestParam(value = "client_id", required = false) String clientId,
            @RequestParam(value = "redirect_uri", required = false) String redirectUri,
            @RequestParam(value = "response_type", required = false) String responseType,
            @RequestParam(value = "code_challenge", required = false) String codeChallenge,
            @RequestParam(value = "code_challenge_method", required = false) String codeChallengeMethod,
            @RequestParam(value = "state", required = false) String state,
            @RequestParam(value = "scope", required = false) String scope,
            @RequestParam(value = "channel", required = false) String channel,
            @RequestParam(value = "device_id", required = false) String deviceId,
            @RequestParam(value = "locale", required = false) String locale
    ) {
        String target = authService.buildHostedAuthorizeRedirectPath(
                clientId, redirectUri, responseType, codeChallenge, codeChallengeMethod,
                state, scope, channel, deviceId, locale
        );
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .location(URI.create(target))
                .build();
    }

    @PostMapping("/oauth2/authorize")
    public OAuth2AuthorizeResponse authorize(
            @RequestBody OAuth2AuthorizeRequest request,
            Authentication authentication
    ) {
        CustomerPrincipal principal = ZongrenAppController.requireCustomer(authentication);
        return authService.authorizeOAuth2(principal, request);
    }

    @PostMapping(
            value = "/oauth2/token",
            consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OAuth2TokenResponse> exchangeTokenForm(HttpServletRequest request) {
        OAuth2TokenRequest tokenReq = new OAuth2TokenRequest(
                request.getParameter("grant_type"),
                request.getParameter("code"),
                request.getParameter("redirect_uri"),
                request.getParameter("client_id"),
                request.getParameter("code_verifier"),
                request.getParameter("refresh_token")
        );
        OAuth2TokenResponse resp = authService.exchangeOAuth2Token(
                tokenReq,
                request.getHeader(HttpHeaders.USER_AGENT),
                ZongrenAppController.extractClientIp(request)
        );
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(resp);
    }

    @PostMapping(
            value = "/oauth2/token",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OAuth2TokenResponse> exchangeTokenJson(
            @RequestBody String rawJson,
            HttpServletRequest request
    ) {
        OAuth2TokenRequest tokenReq = parseJsonTokenRequest(rawJson);
        OAuth2TokenResponse resp = authService.exchangeOAuth2Token(
                tokenReq,
                request.getHeader(HttpHeaders.USER_AGENT),
                ZongrenAppController.extractClientIp(request)
        );
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(resp);
    }

    private OAuth2TokenRequest parseJsonTokenRequest(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new ZongrenOAuth2Exception(400, "invalid_request", "Empty JSON request body");
        }
        try {
            JsonNode node = objectMapper.readTree(rawJson);
            return new OAuth2TokenRequest(
                    textField(node, "grant_type", "grantType"),
                    textField(node, "code", "code"),
                    textField(node, "redirect_uri", "redirectUri"),
                    textField(node, "client_id", "clientId"),
                    textField(node, "code_verifier", "codeVerifier"),
                    textField(node, "refresh_token", "refreshToken")
            );
        } catch (Exception ex) {
            throw new ZongrenOAuth2Exception(400, "invalid_request", "Malformed JSON request body");
        }
    }

    private static String textField(JsonNode node, String snakeName, String camelName) {
        if (node.hasNonNull(snakeName)) {
            return node.get(snakeName).asText();
        }
        if (node.hasNonNull(camelName)) {
            return node.get(camelName).asText();
        }
        return null;
    }

    private static String firstHeaderOrDefault(HttpServletRequest req, String header, String fallback) {
        String val = req.getHeader(header);
        if (val != null && !val.isBlank()) {
            return val.split(",")[0].trim();
        }
        return fallback;
    }
}
