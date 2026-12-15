package top.egon.cola.tianshi.zongren.infrastructure.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "zongren")
public class ZongrenProperties {

    private final JwtProperties jwt = new JwtProperties();
    private final OtpProperties otp = new OtpProperties();
    private final RedisKeyProperties redis = new RedisKeyProperties();
    private final BoduProperties bodu = new BoduProperties();

    @Data
    public static class JwtProperties {
        private String privateKeyPath = "";
        private String publicKeyPath = "";
        private String kid = "zongren-rs256-202612";
        private String issuer = "https://zongren.stellar.internal";
        private String audience = "stellar-toc";
        private int defaultAccessTtlSec = 1800;
        private int defaultRefreshTtlSec = 2592000;
        private int clockSkewSec = 30;
    }

    @Data
    public static class OtpProperties {
        private boolean devEcho = true;
        private int ttlSec = 300;
        private int cooldownSec = 0;
    }

    @Data
    public static class RedisKeyProperties {
        private String sessionKeyPrefix = "stellar:zr:sess";
        private String otpKeyPrefix = "stellar:zr:otp";
    }

    @Data
    public static class BoduProperties {
        private boolean enabled = true;
        private String internalBaseUrl = "http://bodu-service:8080";
        private int timeoutMs = 1500;
    }
}
