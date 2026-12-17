package top.egon.cola.tianshi.zongren.starter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TianquanTestJwtHelper.class)
class ZongrenServiceIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void otpAcademicRegistrationJwtClaimsAndJwksVerification() throws Exception {
        String email = "scholar.lin@mails.tsinghua.edu.cn";
        String otp = requestOtp(email, "zh-CN", true);

        MvcResult regRes = mockMvc.perform(post("/api/v1/zongren/app/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "zh-CN")
                        .content(mapper.writeValueAsString(Map.of(
                                "email", email,
                                "otpCode", otp,
                                "nickname", "林博士",
                                "appCode", "smart-reader",
                                "channel", "desktop",
                                "deviceId", "macbook-m4-01",
                                "deviceName", "MacBook Pro M4"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.customer.eduVerified").value(true))
                .andExpect(jsonPath("$.data.customer.eduDomain").value("mails.tsinghua.edu.cn"))
                .andReturn();

        JsonNode data = mapper.readTree(regRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        String accessToken = data.path("accessToken").asText();
        String refreshToken = data.path("refreshToken").asText();

        SignedJWT parsedAt = SignedJWT.parse(accessToken);
        assertThat(parsedAt.getHeader().getType().getType()).isEqualTo("at+jwt");
        assertThat(parsedAt.getHeader().getKeyID()).isEqualTo("zongren-rs256-202612");
        assertThat(parsedAt.getJWTClaimsSet().getIssuer()).isEqualTo("https://zongren.stellar.internal");
        assertThat(parsedAt.getJWTClaimsSet().getAudience()).containsExactly("stellar-toc");
        assertThat(parsedAt.getJWTClaimsSet().getStringClaim("sub_type")).isEqualTo("CUSTOMER");
        assertThat(parsedAt.getJWTClaimsSet().getStringClaim("token_use")).isEqualTo("access");
        assertThat(parsedAt.getJWTClaimsSet().getBooleanClaim("edu")).isTrue();
        assertThat(parsedAt.getJWTClaimsSet().getStringClaim("app")).isEqualTo("smart-reader");
        assertThat(parsedAt.getJWTClaimsSet().getSubject()).startsWith("c:");

        SignedJWT parsedRt = SignedJWT.parse(refreshToken);
        assertThat(parsedRt.getHeader().getType().getType()).isEqualTo("rt+jwt");
        assertThat(parsedRt.getJWTClaimsSet().getStringClaim("token_use")).isEqualTo("refresh");

        for (String jwksPath : new String[]{"/.well-known/jwks.json", "/oauth2/jwks", "/api/v1/zongren/app/auth/jwks"}) {
            String jwksJson = mockMvc.perform(get(jwksPath))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.keys[0].kid").value("zongren-rs256-202612"))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            JWKSet jwkSet = JWKSet.parse(jwksJson);
            RSAKey rsaKey = (RSAKey) jwkSet.getKeyByKeyId("zongren-rs256-202612");
            assertThat(parsedAt.verify(new RSASSAVerifier(rsaKey.toRSAPublicKey()))).isTrue();
        }

        mockMvc.perform(get("/.well-known/openid-configuration"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issuer").value("https://zongren.stellar.internal"))
                .andExpect(jsonPath("$.code_challenge_methods_supported[0]").value("S256"));

        // Self-service profile & password setup + password login
        mockMvc.perform(patch("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "nickname", "Dr. Lin",
                                "locale", "en-US",
                                "password", "Scholar#2026!"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("Dr. Lin"))
                .andExpect(jsonPath("$.data.passwordConfigured").value(true));

        mockMvc.perform(post("/api/v1/zongren/app/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "Scholar#2026!",
                                "channel", "desktop",
                                "deviceId", "macbook-m4-01"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());
    }

    @Test
    void multiDeviceCapEvictsOldestDeviceAndRotatesRefreshTokens() throws Exception {
        String email = "multidev.reader@ox.ac.uk";

        JsonNode login1 = otpLogin(email, "desktop", "dev-1", "Mac Mini");
        String token1 = login1.path("accessToken").asText();

        Thread.sleep(15L);
        JsonNode login2 = otpLogin(email, "desktop", "dev-2", "Windows Workstation");
        String token2 = login2.path("accessToken").asText();
        String refresh2 = login2.path("refreshToken").asText();

        mockMvc.perform(get("/api/v1/zongren/app/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token1))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/zongren/app/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token2))
                .andExpect(status().isOk());

        Thread.sleep(15L);
        JsonNode login3 = otpLogin(email, "mobile", "dev-3", "iPad Pro");
        String token3 = login3.path("accessToken").asText();
        assertThat(login3.path("evictedDevices").get(0).asText()).isEqualTo("desktop:dev-1");

        // dev-1 was oldest -> evicted (401); dev-2 and dev-3 remain online (200)
        mockMvc.perform(get("/api/v1/zongren/app/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token1))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/zongren/app/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token2))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/zongren/app/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token3))
                .andExpect(status().isOk());

        // Refresh token rotation on dev-2
        MvcResult refreshRes = mockMvc.perform(post("/api/v1/zongren/app/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("refreshToken", refresh2))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andReturn();
        JsonNode rotated = mapper.readTree(refreshRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        String newAccess2 = rotated.path("accessToken").asText();
        assertThat(newAccess2).isNotEqualTo(token2);

        mockMvc.perform(get("/api/v1/zongren/app/me/devices")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + newAccess2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());

        // Self-service device kick on dev-3
        mockMvc.perform(delete("/api/v1/zongren/app/me/devices/dev-3")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + newAccess2))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/zongren/app/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token3))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void oauth21AuthorizationCodeWithPkceS256ForSmartReaderDesktop() throws Exception {
        JsonNode login = otpLogin("pkce.user@mit.edu", "web", "browser-auth", "System Browser");
        String customerBearer = login.path("accessToken").asText();

        String verifier = "smart-reader-rust-desktop-pkce-verifier-2026-12-15-abcdef0123456789";
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII))
        );
        String redirectUri = "http://127.0.0.1:43110/callback";

        // Reject untrusted redirect URI
        mockMvc.perform(post("/oauth2/authorize")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "clientId", "smart-reader-desktop",
                                "redirectUri", "https://evil.example.com/callback",
                                "codeChallenge", challenge,
                                "codeChallengeMethod", "S256"
                        ))))
                .andExpect(status().isBadRequest());

        MvcResult authzRes = mockMvc.perform(post("/oauth2/authorize")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "clientId", "smart-reader-desktop",
                                "redirectUri", redirectUri,
                                "codeChallenge", challenge,
                                "codeChallengeMethod", "S256",
                                "state", "sr-state-77",
                                "channel", "desktop",
                                "deviceId", "sr-rust-macos"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("sr-state-77"))
                .andExpect(jsonPath("$.code").isNotEmpty())
                .andReturn();

        String code = mapper.readTree(authzRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("code").asText();

        // Exchange via standard form-urlencoded
        MvcResult tokenRes = mockMvc.perform(post("/oauth2/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "authorization_code")
                        .param("client_id", "smart-reader-desktop")
                        .param("redirect_uri", redirectUri)
                        .param("code", code)
                        .param("code_verifier", verifier))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token_type").value("Bearer"))
                .andExpect(jsonPath("$.edu_verified").value(true))
                .andExpect(jsonPath("$.access_token").isNotEmpty())
                .andExpect(jsonPath("$.refresh_token").isNotEmpty())
                .andReturn();

        JsonNode oauthTokens = mapper.readTree(tokenRes.getResponse().getContentAsString(StandardCharsets.UTF_8));
        String desktopRefresh = oauthTokens.path("refresh_token").asText();

        // Replaying single-use authorization code must fail
        mockMvc.perform(post("/oauth2/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "authorization_code")
                        .param("client_id", "smart-reader-desktop")
                        .param("redirect_uri", redirectUri)
                        .param("code", code)
                        .param("code_verifier", verifier))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_grant"));

        // Refresh via JSON body on /oauth2/token
        mockMvc.perform(post("/oauth2/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "grant_type", "refresh_token",
                                "refresh_token", desktopRefresh
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").isNotEmpty());
    }

    @Test
    void strictTobVsTocRealmIsolationAdminFreezeAndInternalM2m() throws Exception {
        JsonNode cEndLogin = otpLogin("consumer@example.org", "desktop", "win-pc-09", "Surface Laptop");
        String customerJwt = cEndLogin.path("accessToken").asText();
        long customerId = cEndLogin.path("customer").path("id").asLong();

        String staffJwt = TianquanTestJwtHelper.issueStaffToken(1L, 9001L, "ops.admin", true);
        String serviceJwt = TianquanTestJwtHelper.issueServiceToken("bodu-service", "zongren:read");

        // 1. C-end Customer JWT MUST be rejected on Admin & Internal planes
        mockMvc.perform(get("/api/v1/zongren/admin/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerJwt))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/zongren/internal/customers/" + customerId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerJwt))
                .andExpect(status().isUnauthorized());

        // 2. ToB Staff JWT MUST be rejected on C-end Customer self-service plane
        mockMvc.perform(get("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt))
                .andExpect(status().isUnauthorized());

        // 3. M2M Service JWT succeeds on Internal plane, rejected on Admin workforce plane
        mockMvc.perform(get("/api/v1/zongren/internal/customers/" + customerId + "?tenantId=1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("consumer@example.org"));

        // Polyglot internal token introspect & batch customer query
        mockMvc.perform(post("/api/v1/zongren/internal/tokens/introspect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("token", customerJwt))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/zongren/internal/tokens/introspect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("token", customerJwt))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.data.sub").value("c:" + customerId))
                .andExpect(jsonPath("$.data.customerId").value(customerId))
                .andExpect(jsonPath("$.data.email").value("consumer@example.org"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        mockMvc.perform(post("/api/v1/zongren/internal/tokens/introspect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("token", staffJwt))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false))
                .andExpect(jsonPath("$.data.reason").value("NOT_CUSTOMER_TOKEN"));

        mockMvc.perform(post("/api/v1/zongren/internal/customers/batch-query")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "customerIds", java.util.List.of(customerId, 999999L)
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(customerId))
                .andExpect(jsonPath("$.data[0].email").value("consumer@example.org"));

        mockMvc.perform(get("/api/v1/zongren/admin/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt))
                .andExpect(status().isUnauthorized());

        // 4. Workforce Staff JWT succeeds on Admin overview report (no internal issuer/jwks/clientId leakage),
        //    customer directory, client apps, and sessions
        mockMvc.perform(get("/api/v1/zongren/admin/overview")
                        .param("days", "7")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCustomers").isNumber())
                .andExpect(jsonPath("$.data.activeClientApps").isNumber())
                .andExpect(jsonPath("$.data.active7dCustomers").isNumber())
                .andExpect(jsonPath("$.data.passwordConfiguredCustomers").isNumber())
                .andExpect(jsonPath("$.data.windowDays").value(7))
                .andExpect(jsonPath("$.data.dailyTrends.length()").value(7))
                .andExpect(jsonPath("$.data.appBreakdown").isArray())
                .andExpect(jsonPath("$.data.channelBreakdown").isArray())
                .andExpect(jsonPath("$.data.registerSourceBreakdown").isArray())
                .andExpect(jsonPath("$.data.topEduDomains").isArray())
                .andExpect(jsonPath("$.data.issuer").doesNotExist())
                .andExpect(jsonPath("$.data.jwksUri").doesNotExist())
                .andExpect(jsonPath("$.data.defaultClientId").doesNotExist());

        mockMvc.perform(get("/api/v1/zongren/admin/customers")
                        .param("keyword", "consumer@example.org")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));

        mockMvc.perform(get("/api/v1/zongren/admin/customers/" + customerId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.identities[0].identityType").value("EMAIL"));

        MvcResult createClientRes = mockMvc.perform(post("/api/v1/zongren/admin/client-apps")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "appCode", "smart-notes",
                                "clientId", "smart-notes-mobile",
                                "appNameZh", "星垣随笔",
                                "appNameEn", "Stellar Notes",
                                "redirectUris", "stellarnotes://auth/cb",
                                "defaultMaxDevices", 3
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.clientId").value("smart-notes-mobile"))
                .andReturn();
        long createdAppId = mapper.readTree(createClientRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();

        mockMvc.perform(put("/api/v1/zongren/admin/client-apps/" + createdAppId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "appCode", "smart-notes",
                                "clientId", "smart-notes-mobile",
                                "appNameZh", "星垣学术随笔",
                                "appNameEn", "Stellar Scholar Notes",
                                "redirectUris", "stellarnotes://auth/cb",
                                "defaultMaxDevices", 4
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultMaxDevices").value(4));

        // 5. Freezing customer via Admin immediately evicts all active C-end sessions
        mockMvc.perform(patch("/api/v1/zongren/admin/customers/" + customerId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "status", "SUSPENDED",
                                "reason", "Risk control test"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        mockMvc.perform(get("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerJwt))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/zongren/internal/tokens/introspect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("token", customerJwt))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false))
                .andExpect(jsonPath("$.data.reason").value("SESSION_REVOKED"));
    }

    @Test
    void localizesApiMessagesByAcceptLanguageHeader() throws Exception {
        mockMvc.perform(post("/api/v1/zongren/app/auth/send-otp")
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "zh-CN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", "not-an-email"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("邮箱格式无效"));

        mockMvc.perform(post("/api/v1/zongren/app/auth/send-otp")
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "en-US,en;q=0.9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", "not-an-email"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid email address"));

        requestOtp("bilingual@nus.edu.sg", "en-US", true);
    }

    private String requestOtp(String email, String acceptLang, boolean expectEdu) throws Exception {
        String expectedMsg = acceptLang.startsWith("en")
                ? "Verification code sent to your email"
                : "验证码已发送至邮箱";
        MvcResult otpRes = mockMvc.perform(post("/api/v1/zongren/app/auth/send-otp")
                        .header(HttpHeaders.ACCEPT_LANGUAGE, acceptLang)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "email", email,
                                "purpose", "LOGIN"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(expectedMsg))
                .andExpect(jsonPath("$.data.isEduEmail").value(expectEdu))
                .andReturn();
        return mapper.readTree(otpRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("debugOtpCode").asText();
    }

    private JsonNode otpLogin(String email, String channel, String deviceId, String deviceName) throws Exception {
        boolean expectEdu = email.endsWith(".edu") || email.endsWith(".ac.uk") || email.endsWith(".edu.cn") || email.endsWith(".edu.sg");
        String otp = requestOtp(email, "zh-CN", expectEdu);
        MvcResult loginRes = mockMvc.perform(post("/api/v1/zongren/app/auth/login-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "email", email,
                                "otpCode", otp,
                                "appCode", "smart-reader",
                                "channel", channel,
                                "deviceId", deviceId,
                                "deviceName", deviceName
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return mapper.readTree(loginRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
    }
}
