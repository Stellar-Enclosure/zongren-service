package top.egon.cola.tianshi.zongren.auth.starter;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Data
@ConfigurationProperties(prefix = "zongren.auth")
public class ZongrenAuthProperties {

    private boolean enabled = true;
    private String issuer = "https://zongren.stellar.internal";
    private String jwksUri = "http://zongren-service:8080/.well-known/jwks.json";
    private String audience = "stellar-toc";
    private String trustCertPath = "/etc/stellar/trust/ca.crt";
    private Duration clockSkew = Duration.ofSeconds(30);
    private Duration jwksCacheTtl = Duration.ofMinutes(10);
    private Duration jwksRefreshMinInterval = Duration.ofSeconds(5);
    private RedisProperties redis = new RedisProperties();

    @Data
    public static class RedisProperties {
        private boolean enabled = false;
        private boolean cluster = true;
        private boolean ssl = true;
        private String host = "127.0.0.1";
        private int port = 6379;
        private String username = "";
        private String password = "";
        private String trustCertPath = "/etc/stellar/trust/ca.crt";
        private String keyPrefix = "stellar:zr:sess";
        private int poolSize = 4;
        private int minIdleSize = 1;
    }
}
