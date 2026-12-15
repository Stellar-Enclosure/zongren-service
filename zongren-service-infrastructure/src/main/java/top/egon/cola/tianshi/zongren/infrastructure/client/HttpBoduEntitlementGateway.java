package top.egon.cola.tianshi.zongren.infrastructure.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import top.egon.cola.platform.tianquan.auth.starter.TianquanAuthProperties;
import top.egon.cola.platform.tianquan.auth.starter.TianquanClientCredentialsClient;
import top.egon.cola.tianshi.zongren.domain.gateway.BoduEntitlementGateway;
import top.egon.cola.tianshi.zongren.infrastructure.config.ZongrenProperties;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class HttpBoduEntitlementGateway implements BoduEntitlementGateway {

    private final ZongrenProperties zongrenProperties;
    private final TianquanAuthProperties tianquanAuthProperties;
    private final TianquanClientCredentialsClient credentialsClient;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public HttpBoduEntitlementGateway(
            ZongrenProperties zongrenProperties,
            TianquanAuthProperties tianquanAuthProperties,
            TianquanClientCredentialsClient credentialsClient,
            ObjectMapper objectMapper
    ) {
        this.zongrenProperties = zongrenProperties;
        this.tianquanAuthProperties = tianquanAuthProperties;
        this.credentialsClient = credentialsClient;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(500, zongrenProperties.getBodu().getTimeoutMs())))
                .build();
    }

    private boolean isM2mConfigured() {
        if (!zongrenProperties.getBodu().isEnabled()) {
            return false;
        }
        String clientId = tianquanAuthProperties.getClient().getClientId();
        String clientSecret = tianquanAuthProperties.getClient().getClientSecret();
        return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
    }

    @Override
    public int resolveMaxOnlineDevices(long tenantId, long customerId, String appCode, int defaultMaxDevices) {
        int fallback = Math.max(1, defaultMaxDevices);
        if (!isM2mConfigured()) {
            return fallback;
        }
        try {
            Map<String, String> headers = credentialsClient.buildOutboundHeaders(
                    "bodu", List.of("bodu:read"), tenantId, null, null
            );
            String baseUrl = zongrenProperties.getBodu().getInternalBaseUrl().replaceAll("/+$", "");
            String encodedApp = URLEncoder.encode(appCode == null ? "smart-reader" : appCode, StandardCharsets.UTF_8);
            URI uri = URI.create(baseUrl + "/api/v1/bodu/internal/entitlements/" + tenantId + "/" + customerId + "?appCode=" + encodedApp);

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMillis(Math.max(500, zongrenProperties.getBodu().getTimeoutMs())))
                    .header("Accept", "application/json")
                    .GET();
            headers.forEach(reqBuilder::header);

            HttpResponse<String> resp = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200) {
                return fallback;
            }
            JsonNode root = objectMapper.readTree(resp.body());
            JsonNode data = root.has("data") ? root.path("data") : root;
            int maxDevices = data.path("maxOnlineDevices").asInt(0);
            return maxDevices > 0 ? maxDevices : fallback;
        } catch (Exception ex) {
            log.debug("Bodu entitlement lookup unavailable for tid={} cid={}, falling back to defaultMaxDevices={}: {}",
                    tenantId, customerId, fallback, ex.getMessage());
            return fallback;
        }
    }

    @Override
    public void bootstrapNewCustomer(long tenantId, long customerId, String appCode, boolean eduVerified) {
        if (!isM2mConfigured()) {
            return;
        }
        try {
            Map<String, String> headers = credentialsClient.buildOutboundHeaders(
                    "bodu", List.of("bodu:grant"), tenantId, null, null
            );
            String baseUrl = zongrenProperties.getBodu().getInternalBaseUrl().replaceAll("/+$", "");
            URI uri = URI.create(baseUrl + "/api/v1/bodu/internal/customers/bootstrap");

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tenantId", tenantId);
            payload.put("customerId", customerId);
            payload.put("appCode", appCode == null ? "smart-reader" : appCode);
            payload.put("eduVerified", eduVerified);
            payload.put("sourceRef", "zr-reg-" + customerId);

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMillis(Math.max(500, zongrenProperties.getBodu().getTimeoutMs())))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8));
            headers.forEach(reqBuilder::header);

            HttpResponse<String> resp = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() >= 400) {
                log.warn("Bodu customer bootstrap returned HTTP {} for tid={} cid={}", resp.statusCode(), tenantId, customerId);
            }
        } catch (Exception ex) {
            log.warn("Bodu customer bootstrap unreachable for tid={} cid={} (non-blocking): {}",
                    tenantId, customerId, ex.getMessage());
        }
    }
}
