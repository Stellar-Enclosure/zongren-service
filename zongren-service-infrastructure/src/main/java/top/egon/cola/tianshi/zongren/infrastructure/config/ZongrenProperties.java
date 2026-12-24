package top.egon.cola.tianshi.zongren.infrastructure.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@Data
@ConfigurationProperties(prefix = "zongren")
public class ZongrenProperties {

    private final OtpProperties otp = new OtpProperties();
    private final RedisKeyProperties redis = new RedisKeyProperties();
    private final BoduProperties bodu = new BoduProperties();
    private final ChuansheProperties chuanshe = new ChuansheProperties();
    private final CorsProperties cors = new CorsProperties();

    @Data
    public static class OtpProperties {
        private boolean devEcho = true;
        private int ttlSec = 300;
        private int cooldownSec = 0;
    }

    @Data
    public static class RedisKeyProperties {
        private String otpKeyPrefix = "stellar:zr:otp";
    }

    @Data
    public static class BoduProperties {
        private boolean enabled = true;
        private String internalBaseUrl = "http://bodu-service:8080";
        private int timeoutMs = 1500;
    }

    @Data
    public static class ChuansheProperties {
        private boolean enabled = false;
        private String internalBaseUrl = "http://chuanshe-service:8080";
        private int timeoutMs = 3000;
    }

    @Data
    public static class CorsProperties {
        private List<String> allowedOriginPatterns = new ArrayList<>(List.of(
                "https://*.stellar.k8s.internal.egon.top",
                "http://127.0.0.1:*",
                "http://localhost:*"
        ));
    }
}
