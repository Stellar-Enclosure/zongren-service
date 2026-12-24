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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import top.egon.cola.platform.tianquan.auth.starter.TianquanSessionStore;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanCompiledScopeVO;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScopeProvider;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanMeDataScopeVO;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "tianquan.auth.data-scope.fail-closed=true",
        "spring.datasource.url=jdbc:h2:mem:zongren_datascope_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TianquanTestJwtHelper.class, ZongrenDataScopeIntegrationTest.TestDataScopeConfig.class})
class ZongrenDataScopeIntegrationTest {

    private static final Map<String, TianquanMeDataScopeVO> TOKEN_SCOPES = new ConcurrentHashMap<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class TestDataScopeConfig {
        @Bean
        @Primary
        TianquanDataScopeProvider testDataScopeProvider() {
            return (rawBearerToken, appCode) -> Optional.ofNullable(TOKEN_SCOPES.get(rawBearerToken));
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TianquanSessionStore tianquanSessionStore;

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void clearTokenRegistry() {
        TOKEN_SCOPES.clear();
    }

    @Test
    void enforcesDeptAndSubReadWriteScopeMissingActionFailClosedAndLeavesAppPlaneUntouched() throws Exception {
        // Seed Dept A (101), SubDept A1 (102), and Dept B (201) client apps, customers, and sessions
        jdbcTemplate.update("""
                INSERT INTO zr_client_app (
                    tenant_id, app_code, client_id, app_name_zh, app_name_en,
                    client_type, redirect_uris, allowed_channels, default_max_devices,
                    access_ttl_sec, refresh_ttl_sec, status, org_id, dept_id, create_user_id
                ) VALUES
                (1, 'app-dept-a', 'client-dept-a', '部门A应用', 'Dept A App', 'PUBLIC_PKCE', 'http://localhost', 'web', 2, 1800, 3600, 'ACTIVE', 10, 101, 'seed_a'),
                (1, 'app-sub-a1', 'client-sub-a1', '子部门A1应用', 'SubDept A1 App', 'PUBLIC_PKCE', 'http://localhost', 'web', 2, 1800, 3600, 'ACTIVE', 10, 102, 'seed_a1'),
                (1, 'app-dept-b', 'client-dept-b', '部门B应用', 'Dept B App', 'PUBLIC_PKCE', 'http://localhost', 'web', 2, 1800, 3600, 'ACTIVE', 10, 201, 'seed_b')
                """);

        Long appA1Id = jdbcTemplate.queryForObject("SELECT id FROM zr_client_app WHERE client_id = 'client-sub-a1'", Long.class);
        Long appBId = jdbcTemplate.queryForObject("SELECT id FROM zr_client_app WHERE client_id = 'client-dept-b'", Long.class);
        assertThat(appA1Id).isNotNull();
        assertThat(appBId).isNotNull();

        jdbcTemplate.update("""
                INSERT INTO zr_customer (
                    tenant_id, customer_no, email, password_hash, nickname, avatar_url, locale,
                    edu_verified, edu_domain, register_app_code, register_source, status,
                    org_id, dept_id, create_user_id
                ) VALUES
                (1, 'C-DS-A', 'ds.a@example.com', '', 'Dept A Customer', '', 'zh-CN', FALSE, '', 'smart-reader', 'EMAIL_OTP', 'ACTIVE', 10, 101, 'seed_a'),
                (1, 'C-DS-A1', 'ds.a1@example.com', '', 'SubDept A1 Customer', '', 'zh-CN', FALSE, '', 'smart-reader', 'EMAIL_OTP', 'ACTIVE', 10, 102, 'seed_a1'),
                (1, 'C-DS-B', 'ds.b@example.com', '', 'Dept B Customer', '', 'zh-CN', FALSE, '', 'smart-reader', 'EMAIL_OTP', 'ACTIVE', 10, 201, 'seed_b')
                """);
        Long custAId = jdbcTemplate.queryForObject("SELECT id FROM zr_customer WHERE customer_no = 'C-DS-A'", Long.class);
        Long custBId = jdbcTemplate.queryForObject("SELECT id FROM zr_customer WHERE customer_no = 'C-DS-B'", Long.class);

        Timestamp futureExp = Timestamp.from(Instant.now().plus(2, ChronoUnit.HOURS));
        jdbcTemplate.update("""
                INSERT INTO zr_device_session (
                    session_id, tenant_id, customer_id, email, app_code, channel,
                    device_id, device_name, platform, ip_address, expires_at, revoked,
                    org_id, dept_id, create_user_id
                ) VALUES
                ('sess-ds-a', 1, ?, 'ds.a@example.com', 'smart-reader', 'desktop', 'd-a', 'Mac A', 'macOS', '127.0.0.1', ?, FALSE, 10, 101, 'seed_a'),
                ('sess-ds-a1', 1, ?, 'ds.a1@example.com', 'smart-reader', 'desktop', 'd-a1', 'Mac A1', 'macOS', '127.0.0.1', ?, FALSE, 10, 102, 'seed_a1'),
                ('sess-ds-b', 1, ?, 'ds.b@example.com', 'smart-reader', 'desktop', 'd-b', 'Mac B', 'macOS', '127.0.0.1', ?, FALSE, 10, 201, 'seed_b')
                """, custAId, futureExp, custAId, futureExp, custBId, futureExp);

        // Build test actors
        TianquanCompiledScopeVO deptAndSubA = TianquanCompiledScopeVO.of(
                "DEPT_AND_SUB", false, false, List.of(), List.of(101L, 102L)
        );
        String deptAMgrJwt = TianquanTestJwtHelper.issueStaffToken(1L, 501L, "dept_a_mgr", false);
        TOKEN_SCOPES.put(deptAMgrJwt, new TianquanMeDataScopeVO(
                1L, "control", false, false, 501L, 501L, "dept_a_mgr", "Dept A Manager",
                10L, 101L, List.of(), List.of(10L), List.of(101L),
                Set.of("DEPT_MGR"), Set.of("zongren"),
                Set.of("zongren.page.overview", "zongren.page.clients", "zongren.page.customers", "zongren.page.sessions"),
                Set.of("zongren:client:write", "zongren:customer:status", "zongren:session:revoke"),
                Map.of(
                        "zongren.page.overview", deptAndSubA,
                        "zongren.page.clients", deptAndSubA,
                        "zongren.page.customers", deptAndSubA,
                        "zongren.page.sessions", deptAndSubA
                ),
                Map.of(
                        "zongren:client:write", deptAndSubA,
                        "zongren:customer:status", deptAndSubA,
                        "zongren:session:revoke", deptAndSubA
                )
        ));

        String readOnlyJwt = TianquanTestJwtHelper.issueStaffToken(1L, 502L, "dept_a_viewer", false);
        TOKEN_SCOPES.put(readOnlyJwt, new TianquanMeDataScopeVO(
                1L, "control", false, false, 502L, 502L, "dept_a_viewer", "Dept A Viewer",
                10L, 101L, List.of(), List.of(10L), List.of(101L),
                Set.of("DEPT_VIEWER"), Set.of("zongren"),
                Set.of("zongren.page.clients", "zongren.page.customers"),
                Set.of(), // missing zongren:client:write & zongren:customer:status
                Map.of(
                        "zongren.page.clients", deptAndSubA,
                        "zongren.page.customers", deptAndSubA
                ),
                Map.of()
        ));

        String superAdminJwt = TianquanTestJwtHelper.issueStaffToken(1L, 1L, "super.admin", true);
        TOKEN_SCOPES.put(superAdminJwt, new TianquanMeDataScopeVO(
                1L, "control", true, false, 1L, 1L, "super.admin", "Super Admin",
                10L, 100L, List.of(), List.of(), List.of(),
                Set.of("SYSTEM_SUPER_ADMIN"), Set.of("zongren"),
                Set.of(), Set.of(), Map.of(), Map.of()
        ));

        // 1. DEPT_AND_SUB sees Dept A + SubDept A1 overview stats, NOT Dept B
        mockMvc.perform(get("/api/v1/zongren/admin/overview")
                        .param("days", "14")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deptAMgrJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCustomers").value(2))
                .andExpect(jsonPath("$.data.onlineDeviceSessions").value(2))
                .andExpect(jsonPath("$.data.activeClientApps").value(2))
                .andExpect(jsonPath("$.data.windowDays").value(14))
                .andExpect(jsonPath("$.data.dailyTrends.length()").value(14))
                .andExpect(jsonPath("$.data.issuer").doesNotExist());

        // 1b. DEPT_AND_SUB sees Dept A + SubDept A1 client apps, NOT Dept B
        MvcResult clientsRes = mockMvc.perform(get("/api/v1/zongren/admin/client-apps")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deptAMgrJwt))
                .andExpect(status().isOk())
                .andReturn();
        List<String> visibleClients = extractFieldList(clientsRes, "clientId");
        assertThat(visibleClients).contains("client-dept-a", "client-sub-a1");
        assertThat(visibleClients).doesNotContain("client-dept-b");

        // 2. DEPT_AND_SUB sees Dept A + SubDept A1 customers, NOT Dept B; direct detail on Dept B -> 403
        MvcResult customersRes = mockMvc.perform(get("/api/v1/zongren/admin/customers")
                        .param("keyword", "ds.")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deptAMgrJwt))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode customerRecords = mapper.readTree(customersRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("records");
        List<String> visibleEmails = new ArrayList<>();
        customerRecords.forEach(n -> visibleEmails.add(n.path("email").asText()));
        assertThat(visibleEmails).containsExactlyInAnyOrder("ds.a@example.com", "ds.a1@example.com");

        mockMvc.perform(get("/api/v1/zongren/admin/customers/" + custBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deptAMgrJwt))
                .andExpect(status().isForbidden());

        // 3. DEPT_AND_SUB sees Dept A + SubDept A1 sessions, NOT Dept B
        MvcResult sessionsRes = mockMvc.perform(get("/api/v1/zongren/admin/sessions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deptAMgrJwt))
                .andExpect(status().isOk())
                .andReturn();
        List<String> visibleSessions = extractFieldList(sessionsRes, "sessionId");
        assertThat(visibleSessions).contains("sess-ds-a", "sess-ds-a1");
        assertThat(visibleSessions).doesNotContain("sess-ds-b");

        // 4. DEPT_AND_SUB editing Dept B client app / customer status / revoking Dept B session -> HTTP 403!
        mockMvc.perform(put("/api/v1/zongren/admin/client-apps/" + appBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deptAMgrJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "appCode", "app-dept-b",
                                "clientId", "client-dept-b",
                                "appNameZh", "越权修改",
                                "appNameEn", "Unauthorized Edit"
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/v1/zongren/admin/customers/" + custBId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deptAMgrJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("status", "FROZEN", "reason", "cross-dept"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/zongren/admin/sessions/sess-ds-b/revoke")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deptAMgrJwt))
                .andExpect(status().isForbidden());

        // 5. DEPT_AND_SUB CAN edit SubDept A1 row and create new row stamped with (orgId=10, deptId=101, createUserId=dept_a_mgr)
        mockMvc.perform(put("/api/v1/zongren/admin/client-apps/" + appA1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deptAMgrJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "appCode", "app-sub-a1",
                                "clientId", "client-sub-a1",
                                "appNameZh", "子部门A1应用-已更新",
                                "appNameEn", "SubDept A1 App Updated"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.appNameEn").value("SubDept A1 App Updated"));

        MvcResult createdAppRes = mockMvc.perform(post("/api/v1/zongren/admin/client-apps")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deptAMgrJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "appCode", "app-created-a",
                                "clientId", "client-created-a",
                                "appNameZh", "部门A新建应用",
                                "appNameEn", "Dept A Created App"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        long createdAppId = mapper.readTree(createdAppRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
        Map<String, Object> stamped = jdbcTemplate.queryForMap(
                "SELECT org_id, dept_id, create_user_id FROM zr_client_app WHERE id = ?", createdAppId
        );
        assertThat(((Number) stamped.get("org_id")).longValue()).isEqualTo(10L);
        assertThat(((Number) stamped.get("dept_id")).longValue()).isEqualTo(101L);
        assertThat(stamped.get("create_user_id")).isEqualTo("dept_a_mgr");

        // 6. Actor missing action zongren:client:write gets HTTP 403 on POST/PUT, but GET succeeds
        mockMvc.perform(get("/api/v1/zongren/admin/client-apps")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + readOnlyJwt))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/zongren/admin/client-apps")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + readOnlyJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "appCode", "app-denied",
                                "clientId", "client-denied",
                                "appNameZh", "无权创建",
                                "appNameEn", "Denied App"
                        ))))
                .andExpect(status().isForbidden());

        // Missing menu zongren.page.sessions -> HTTP 403
        mockMvc.perform(get("/api/v1/zongren/admin/sessions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + readOnlyJwt))
                .andExpect(status().isForbidden());

        // 7. Fail-closed: staff token with NO resolved DataScope -> HTTP 403
        String unresolvedStaffJwt = TianquanTestJwtHelper.issueStaffToken(1L, 999L, "unknown.staff", false);
        mockMvc.perform(get("/api/v1/zongren/admin/client-apps")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + unresolvedStaffJwt))
                .andExpect(status().isForbidden());

        // 8. superAdmin / ALL sees ALL rows (Dept A, SubDept A1, Dept B, and newly created)
        MvcResult superRes = mockMvc.perform(get("/api/v1/zongren/admin/client-apps")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superAdminJwt))
                .andExpect(status().isOk())
                .andReturn();
        List<String> superClients = extractFieldList(superRes, "clientId");
        assertThat(superClients).contains("client-dept-a", "client-sub-a1", "client-dept-b", "client-created-a");

        // 9. C-end /app/** and /internal/** endpoints remain completely unaffected by ToB Staff DataScope!
        String tianquanM2mJwt = TianquanTestJwtHelper.issueServiceToken("tianquan-service", "zongren:internal");
        MvcResult authOtpRes = mockMvc.perform(post("/api/v1/zongren/internal/customers/authenticate-otp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tianquanM2mJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tenantId", 1,
                                "channel", "EMAIL",
                                "email", "toc.unaffected@example.com",
                                "appCode", "smart-reader",
                                "locale", "zh-CN"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newlyRegistered").value(true))
                .andReturn();
        long tocCustomerId = mapper.readTree(authOtpRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("customerId").asLong();

        var issuedToc = TianquanTestJwtHelper.issueCustomerToken(
                tianquanSessionStore,
                1L,
                tocCustomerId,
                "toc.unaffected@example.com",
                "",
                "toc.unaffected",
                false,
                "smart-reader",
                "desktop",
                "toc-dev-1",
                "toc-sid-1",
                2
        );
        mockMvc.perform(get("/api/v1/zongren/app/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + issuedToc.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("toc.unaffected@example.com"));
    }

    private List<String> extractFieldList(MvcResult result, String field) throws Exception {
        JsonNode arr = mapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        List<String> out = new ArrayList<>();
        arr.forEach(n -> out.add(n.path(field).asText()));
        return out;
    }
}
