package top.egon.cola.tianshi.zongren.starter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import top.egon.cola.platform.tianquan.auth.starter.TianquanSessionStore;
import top.egon.cola.tianshi.zongren.domain.gateway.BoduEntitlementGateway;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TianquanTestJwtHelper.class, ZongrenServiceIntegrationTest.RecordingBoduConfig.class})
class ZongrenServiceIntegrationTest {

    record BootstrapCall(long tenantId, long customerId, String appCode, boolean eduVerified) {
    }

    static class RecordingBoduGateway implements BoduEntitlementGateway {
        final List<BootstrapCall> bootstrapCalls = new CopyOnWriteArrayList<>();

        @Override
        public int resolveMaxOnlineDevices(long tenantId, long customerId, String appCode, int defaultMaxDevices) {
            return Math.max(1, defaultMaxDevices);
        }

        @Override
        public void bootstrapNewCustomer(long tenantId, long customerId, String appCode, boolean eduVerified) {
            bootstrapCalls.add(new BootstrapCall(tenantId, customerId, appCode, eduVerified));
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class RecordingBoduConfig {
        @Bean
        @Primary
        RecordingBoduGateway recordingBoduGateway() {
            return new RecordingBoduGateway();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TianquanSessionStore tianquanSessionStore;

    @Autowired
    private RecordingBoduGateway recordingBoduGateway;

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void resetBoduRecorder() {
        recordingBoduGateway.bootstrapCalls.clear();
    }

    @Test
    void internalAuthenticateOtpAutoDetectsAcademicDomainBootstrapsBoduAndRejectsFrozenCustomer() throws Exception {
        String serviceJwt = TianquanTestJwtHelper.issueServiceToken("tianquan-service", "zongren:internal");
        String eduEmail = "Scholar.Lin@mails.tsinghua.edu.cn";

        // 1. First OTP authentication auto-registers academic customer + bootstraps Bodu entitlements
        MvcResult firstRes = mockMvc.perform(post("/api/v1/zongren/internal/customers/authenticate-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "channel", "EMAIL",
                                "email", eduEmail,
                                "appCode", "smart-reader",
                                "locale", "zh-CN"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.email").value("scholar.lin@mails.tsinghua.edu.cn"))
                .andExpect(jsonPath("$.data.eduVerified").value(true))
                .andExpect(jsonPath("$.data.eduDomain").value("mails.tsinghua.edu.cn"))
                .andExpect(jsonPath("$.data.appCode").value("smart-reader"))
                .andExpect(jsonPath("$.data.maxOnlineDevices").value(2))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.newlyRegistered").value(true))
                .andExpect(jsonPath("$.data.customerNo").isNotEmpty())
                .andReturn();

        long customerId = mapper.readTree(firstRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("customerId").asLong();
        assertThat(recordingBoduGateway.bootstrapCalls)
                .containsExactly(new BootstrapCall(1L, customerId, "smart-reader", true));

        // 2. Second OTP authentication hits existing customer (newlyRegistered=false, no duplicate bootstrap)
        mockMvc.perform(post("/api/v1/zongren/internal/customers/authenticate-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "channel", "EMAIL",
                                "email", eduEmail,
                                "appCode", "smart-reader",
                                "locale", "zh-CN"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customerId").value(customerId))
                .andExpect(jsonPath("$.data.newlyRegistered").value(false));
        assertThat(recordingBoduGateway.bootstrapCalls).hasSize(1);

        // 3. SMS OTP auto-registration normalizes E.164 phone
        mockMvc.perform(post("/api/v1/zongren/internal/customers/authenticate-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "channel", "SMS",
                                "phone", "13800138099",
                                "appCode", "smart-reader",
                                "locale", "zh-CN"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phone").value("+8613800138099"))
                .andExpect(jsonPath("$.data.eduVerified").value(false))
                .andExpect(jsonPath("$.data.newlyRegistered").value(true));
        assertThat(recordingBoduGateway.bootstrapCalls).hasSize(2);

        // 4. Freeze academic customer -> internal authenticate-otp returns HTTP 403
        String staffJwt = TianquanTestJwtHelper.issueStaffToken(1L, 9001L, "ops.admin", true);
        mockMvc.perform(patch("/api/v1/zongren/admin/customers/" + customerId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("status", "FROZEN", "reason", "Abuse check"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FROZEN"));

        mockMvc.perform(post("/api/v1/zongren/internal/customers/authenticate-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "channel", "EMAIL",
                                "email", eduEmail,
                                "appCode", "smart-reader"
                        ))))
                .andExpect(status().isForbidden());
    }

    @Test
    void internalRegisterVerifyPasswordFormatsAndResetPasswordRevokesSessions() throws Exception {
        String serviceJwt = TianquanTestJwtHelper.issueServiceToken("tianquan-service", "zongren:internal");
        BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();
        Argon2PasswordEncoder argon2 = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
        Pbkdf2PasswordEncoder pbkdf2 = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();

        // 1. Register with Tianquan {bcrypt}$2a$... passwordHash
        String bcryptPrefixed = "{bcrypt}" + bcrypt.encode("Tianquan#2026!");
        MvcResult regBcryptRes = mockMvc.perform(post("/api/v1/zongren/internal/customers/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "email", "researcher@mit.edu",
                                "passwordHash", bcryptPrefixed,
                                "nickname", "MIT Researcher",
                                "locale", "en-US",
                                "appCode", "smart-reader"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eduVerified").value(true))
                .andExpect(jsonPath("$.data.eduDomain").value("mit.edu"))
                .andExpect(jsonPath("$.data.newlyRegistered").value(true))
                .andReturn();
        long mitCustomerId = mapper.readTree(regBcryptRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("customerId").asLong();
        assertThat(recordingBoduGateway.bootstrapCalls)
                .contains(new BootstrapCall(1L, mitCustomerId, "smart-reader", true));

        // Duplicate email rejected with HTTP 409
        mockMvc.perform(post("/api/v1/zongren/internal/customers/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "email", "researcher@mit.edu",
                                "password", "AnotherPass#1"
                        ))))
                .andExpect(status().isConflict());

        // Verify {bcrypt}$2a$... password succeeds
        mockMvc.perform(post("/api/v1/zongren/internal/customers/verify-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "identifier", "researcher@mit.edu",
                                "rawPassword", "Tianquan#2026!",
                                "appCode", "smart-reader"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customerId").value(mitCustomerId))
                .andExpect(jsonPath("$.data.newlyRegistered").value(false));

        // Wrong / empty / unknown identifier -> HTTP 401
        mockMvc.perform(post("/api/v1/zongren/internal/customers/verify-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "identifier", "researcher@mit.edu",
                                "rawPassword", "WrongPassword!"
                        ))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/zongren/internal/customers/verify-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "identifier", "nobody@mit.edu",
                                "rawPassword", "Tianquan#2026!"
                        ))))
                .andExpect(status().isUnauthorized());

        // 2. Register with raw password (stored as bare $2a$...) + phone, verify via local phone format
        mockMvc.perform(post("/api/v1/zongren/internal/customers/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "phone", "13900139001",
                                "password", "BareBcrypt#88",
                                "appCode", "smart-reader"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phone").value("+8613900139001"));

        mockMvc.perform(post("/api/v1/zongren/internal/customers/verify-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "identifier", "13900139001",
                                "rawPassword", "BareBcrypt#88"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phone").value("+8613900139001"));

        // 3. Verify Argon2 & PBKDF2 password hashes
        String argon2Hash = argon2.encode("Argon2Secret#99");
        mockMvc.perform(post("/api/v1/zongren/internal/customers/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "email", "argon.user@ox.ac.uk",
                                "passwordHash", argon2Hash
                        ))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/zongren/internal/customers/verify-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "identifier", "argon.user@ox.ac.uk",
                                "rawPassword", "Argon2Secret#99"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eduVerified").value(true));

        String pbkdf2Hash = "{pbkdf2}" + pbkdf2.encode("Pbkdf2Secret#77");
        mockMvc.perform(post("/api/v1/zongren/internal/customers/register")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "email", "pbkdf2.user@example.com",
                                "passwordHash", pbkdf2Hash
                        ))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/zongren/internal/customers/verify-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "identifier", "pbkdf2.user@example.com",
                                "rawPassword", "Pbkdf2Secret#77"
                        ))))
                .andExpect(status().isOk());

        // 4. Reset password revokes all active customer sessions in TianquanSessionStore (and 404 when absent)
        mockMvc.perform(post("/api/v1/zongren/internal/customers/reset-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "channel", "EMAIL",
                                "email", "missing.person@example.com",
                                "newPassword", "NewSecret#2026"
                        ))))
                .andExpect(status().isNotFound());

        var activeSession = TianquanTestJwtHelper.issueCustomerToken(
                tianquanSessionStore,
                1L,
                mitCustomerId,
                "researcher@mit.edu",
                "",
                "MIT Researcher",
                true,
                "smart-reader",
                "desktop",
                "mac-studio-01",
                "mit-sid-01",
                2
        );
        mockMvc.perform(get("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + activeSession.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("researcher@mit.edu"));

        mockMvc.perform(post("/api/v1/zongren/internal/customers/reset-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "channel", "EMAIL",
                                "email", "researcher@mit.edu",
                                "passwordHash", "{bcrypt}" + bcrypt.encode("ResetSecret#2027!")
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // Active customer JWT is immediately rejected (401) because TianquanSessionStore was cleared
        mockMvc.perform(get("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + activeSession.accessToken()))
                .andExpect(status().isUnauthorized());

        // Old password fails (401), new password succeeds (200)
        mockMvc.perform(post("/api/v1/zongren/internal/customers/verify-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "identifier", "researcher@mit.edu",
                                "rawPassword", "Tianquan#2026!"
                        ))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/zongren/internal/customers/verify-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "identifier", "researcher@mit.edu",
                                "rawPassword", "ResetSecret#2027!"
                        ))))
                .andExpect(status().isOk());

        // Freezing customer makes verify-password return HTTP 403
        String staffJwt = TianquanTestJwtHelper.issueStaffToken(1L, 9002L, "risk.admin", true);
        mockMvc.perform(post("/api/v1/zongren/admin/customers/" + mitCustomerId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("status", "FROZEN", "reason", "Compromised"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FROZEN"));

        mockMvc.perform(post("/api/v1/zongren/internal/customers/verify-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "identifier", "researcher@mit.edu",
                                "rawPassword", "ResetSecret#2027!"
                        ))))
                .andExpect(status().isForbidden());
    }

    @Test
    void customerSelfServiceProfileBindingAndSharedTianquanDeviceSessionGovernance() throws Exception {
        String serviceJwt = TianquanTestJwtHelper.issueServiceToken("tianquan-service", "zongren:internal");

        // Create mobile-only customer via M2M authenticate-otp
        MvcResult createRes = mockMvc.perform(post("/api/v1/zongren/internal/customers/authenticate-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "channel", "SMS",
                                "phone", "13800138001",
                                "appCode", "smart-reader"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        long customerId = mapper.readTree(createRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("customerId").asLong();

        // Issue two active Tianquan CUSTOMER tokens (desktop + mobile) backed by TianquanSessionStore
        var dev1 = TianquanTestJwtHelper.issueCustomerToken(
                tianquanSessionStore, 1L, customerId, "", "+8613800138001", "用户8001",
                false, "smart-reader", "desktop", "macbook-m4", "sid-mac-1", 3
        );
        var dev2 = TianquanTestJwtHelper.issueCustomerToken(
                tianquanSessionStore, 1L, customerId, "", "+8613800138001", "用户8001",
                false, "smart-reader", "mobile", "ipad-pro", "sid-ipad-2", 3
        );

        // 1. GET & PATCH /api/v1/zongren/app/me
        mockMvc.perform(get("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + dev1.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(customerId))
                .andExpect(jsonPath("$.data.phoneE164").value("+8613800138001"));

        mockMvc.perform(patch("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + dev1.accessToken())
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "en-US")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "nickname", "Dr. Zhang",
                                "locale", "en-US",
                                "password", "SelfService#2026"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Profile updated successfully"))
                .andExpect(jsonPath("$.data.nickname").value("Dr. Zhang"))
                .andExpect(jsonPath("$.data.passwordConfigured").value(true));

        // 2. Self-service academic email binding via /me/send-otp + /me/bind-email upgrades eduVerified=true
        MvcResult otpRes = mockMvc.perform(post("/api/v1/zongren/app/me/send-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + dev1.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "channel", "EMAIL",
                                "email", "dr.zhang@tsinghua.edu.cn"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isEduEmail").value(true))
                .andReturn();
        String otpCode = mapper.readTree(otpRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("debugOtpCode").asText();

        mockMvc.perform(post("/api/v1/zongren/app/me/bind-email")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + dev1.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "email", "dr.zhang@tsinghua.edu.cn",
                                "otpCode", otpCode
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("dr.zhang@tsinghua.edu.cn"))
                .andExpect(jsonPath("$.data.eduVerified").value(true))
                .andExpect(jsonPath("$.data.eduDomain").value("tsinghua.edu.cn"));

        // 3. GET /api/v1/zongren/app/me/devices lists active sessions from TianquanSessionStore
        mockMvc.perform(get("/api/v1/zongren/app/me/devices")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + dev1.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].sessionId").value("sid-mac-1"))
                .andExpect(jsonPath("$.data[0].currentDevice").value(true));

        // 4. DELETE /api/v1/zongren/app/me/devices/{sessionId} revokes dev2 in TianquanSessionStore
        mockMvc.perform(delete("/api/v1/zongren/app/me/devices/sid-ipad-2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + dev1.accessToken()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + dev2.accessToken()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + dev1.accessToken()))
                .andExpect(status().isOk());
    }

    @Test
    void strictPlaneIsolationAdminSessionRevokeAndAdminFreezeEvictsCustomerTokens() throws Exception {
        String serviceJwt = TianquanTestJwtHelper.issueServiceToken("tianquan-service", "zongren:internal");
        String staffJwt = TianquanTestJwtHelper.issueStaffToken(1L, 9005L, "ops.director", true);

        MvcResult createdRes = mockMvc.perform(post("/api/v1/zongren/internal/customers/authenticate-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "channel", "EMAIL",
                                "email", "consumer@example.org",
                                "appCode", "smart-reader"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        long customerId = mapper.readTree(createdRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("customerId").asLong();

        var sessA = TianquanTestJwtHelper.issueCustomerToken(
                tianquanSessionStore, 1L, customerId, "consumer@example.org", "", "consumer",
                false, "smart-reader", "desktop", "win-pc-01", "sid-win-01", 3
        );
        var sessB = TianquanTestJwtHelper.issueCustomerToken(
                tianquanSessionStore, 1L, customerId, "consumer@example.org", "", "consumer",
                false, "smart-reader", "web", "browser-02", "sid-web-02", 3
        );
        String customerJwt = sessA.accessToken();

        // 1. CUSTOMER token rejected on /admin/** and /internal/**
        mockMvc.perform(get("/api/v1/zongren/admin/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerJwt))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/zongren/internal/customers/" + customerId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerJwt))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/zongren/internal/customers/authenticate-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        // 2. WORKFORCE token rejected on /app/** and /internal/**
        mockMvc.perform(get("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/zongren/internal/customers/" + customerId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt))
                .andExpect(status().isUnauthorized());

        // 3. M2M SERVICE token succeeds on /internal/**, rejected on /admin/** and /app/**
        mockMvc.perform(get("/api/v1/zongren/internal/customers/" + customerId + "?tenantId=1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("consumer@example.org"));
        mockMvc.perform(get("/api/v1/zongren/admin/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt))
                .andExpect(status().isUnauthorized());

        // 4. Duplicate OAuth2 / /app/auth/* endpoints are removed (require authentication instead of public OAuth2)
        mockMvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/oauth2/token"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/zongren/app/auth/login"))
                .andExpect(status().isUnauthorized());

        // 5. Internal token introspect & batch query work against Tianquan customer tokens & TianquanSessionStore
        mockMvc.perform(post("/api/v1/zongren/internal/tokens/introspect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("token", customerJwt))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.data.customerId").value(customerId))
                .andExpect(jsonPath("$.data.email").value("consumer@example.org"));

        mockMvc.perform(post("/api/v1/zongren/internal/customers/batch-query")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "customerIds", List.of(customerId, 999999L)
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        // 6. Admin session revoke evicts target session from TianquanSessionStore
        mockMvc.perform(post("/api/v1/zongren/admin/sessions/sid-web-02/revoke")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sessB.accessToken()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerJwt))
                .andExpect(status().isOk());

        // 7. Admin freeze (status -> FROZEN) immediately revokes all customer sessions in TianquanSessionStore
        mockMvc.perform(patch("/api/v1/zongren/admin/customers/" + customerId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "status", "FROZEN",
                                "reason", "Risk control test"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FROZEN"));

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
}
