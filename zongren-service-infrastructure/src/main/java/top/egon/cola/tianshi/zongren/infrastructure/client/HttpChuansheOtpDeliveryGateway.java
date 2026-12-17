package top.egon.cola.tianshi.zongren.infrastructure.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import top.egon.cola.platform.tianquan.auth.starter.TianquanAuthProperties;
import top.egon.cola.platform.tianquan.auth.starter.TianquanClientCredentialsClient;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.domain.gateway.OtpDeliveryGateway;
import top.egon.cola.tianshi.zongren.infrastructure.config.ZongrenProperties;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
public class HttpChuansheOtpDeliveryGateway implements OtpDeliveryGateway {

    private final ZongrenProperties zongrenProperties;
    private final TianquanAuthProperties tianquanAuthProperties;
    private final TianquanClientCredentialsClient credentialsClient;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public HttpChuansheOtpDeliveryGateway(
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
                .connectTimeout(Duration.ofMillis(Math.max(500, zongrenProperties.getChuanshe().getTimeoutMs())))
                .build();
    }

    private boolean isChuansheReady() {
        if (!zongrenProperties.getChuanshe().isEnabled()) {
            return false;
        }
        String clientId = tianquanAuthProperties.getClient().getClientId();
        String clientSecret = tianquanAuthProperties.getClient().getClientSecret();
        return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
    }

    @Override
    public OtpDeliveryReceipt deliverOtp(
            long tenantId,
            String channel,
            String destination,
            String code,
            String purpose,
            String locale,
            String appCode,
            int ttlSeconds
    ) {
        if (!isChuansheReady()) {
            log.debug("Chuanshe OTP delivery disabled or M2M unconfigured; using local-dev mode for channel={}", channel);
            return new OtpDeliveryReceipt("LOCAL_DEV", "local-dev", true);
        }
        try {
            Map<String, String> headers = credentialsClient.buildOutboundHeaders(
                    "chuanshe", List.of("chuanshe:send"), tenantId, null, null
            );
            String baseUrl = zongrenProperties.getChuanshe().getInternalBaseUrl().replaceAll("/+$", "");
            URI uri = URI.create(baseUrl + "/api/v1/chuanshe/internal/messages/send-otp");

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tenantId", tenantId);
            payload.put("channel", channel);
            payload.put("destination", destination);
            payload.put("code", code);
            payload.put("purpose", purpose);
            payload.put("locale", locale == null || locale.isBlank() ? "zh-CN" : locale);
            payload.put("appCode", appCode == null || appCode.isBlank() ? "zongren" : appCode);
            payload.put("ttlSeconds", ttlSeconds);
            payload.put("recipientType", "CONSUMER");
            payload.put("recipientId", destination);
            payload.put("idempotencyKey", "zr-otp-" + UUID.randomUUID());

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMillis(Math.max(500, zongrenProperties.getChuanshe().getTimeoutMs())))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8));
            headers.forEach(reqBuilder::header);

            HttpResponse<String> resp = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                log.warn("Chuanshe OTP delivery returned HTTP {} for tid={} channel={}", resp.statusCode(), tenantId, channel);
                throw new ZongrenBizException(502, "err.otp_delivery_failed");
            }
            JsonNode root = objectMapper.readTree(resp.body());
            JsonNode data = root.has("data") ? root.path("data") : root;
            String status = data.path("deliveryStatus").asText("SENT");
            String providerCode = data.path("providerCode").asText("chuanshe");
            boolean sandboxed = data.path("sandboxed").asBoolean(false);
            return new OtpDeliveryReceipt(status, providerCode, sandboxed);
        } catch (ZongrenBizException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("Chuanshe OTP delivery failed for tid={} channel={}: {}", tenantId, channel, ex.getMessage());
            throw new ZongrenBizException(502, "err.otp_delivery_failed");
        }
    }
}
