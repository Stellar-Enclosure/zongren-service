package top.egon.cola.tianshi.zongren.infrastructure.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.ClusterServersConfig;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import top.egon.cola.platform.tianquan.auth.starter.TianquanAuthProperties;
import top.egon.cola.tianshi.zongren.domain.gateway.MultiDeviceSessionStore;
import top.egon.cola.tianshi.zongren.domain.gateway.OtpStore;
import top.egon.cola.tianshi.zongren.infrastructure.session.InMemoryMultiDeviceSessionStore;
import top.egon.cola.tianshi.zongren.infrastructure.session.InMemoryOtpStore;
import top.egon.cola.tianshi.zongren.infrastructure.session.RedissonMultiDeviceSessionStore;
import top.egon.cola.tianshi.zongren.infrastructure.session.RedissonOtpStore;

import javax.net.ssl.TrustManagerFactory;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.time.Clock;

@Slf4j
@Configuration
@EnableConfigurationProperties(ZongrenProperties.class)
public class ZongrenInfrastructureConfiguration {

    private RedissonClient zongrenRedissonClient;

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    public Clock utcClock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnMissingBean(ObjectMapper.class)
    public ObjectMapper zongrenObjectMapper() {
        return new ObjectMapper()
                .findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @Bean
    public MultiDeviceSessionStore multiDeviceSessionStore(
            TianquanAuthProperties tianquanAuthProperties,
            ZongrenProperties zongrenProperties,
            ObjectProvider<ObjectMapper> objectMapperProvider
    ) {
        TianquanAuthProperties.RedisProperties redis = tianquanAuthProperties.getRedis();
        if (!redis.isEnabled()) {
            log.info("Zongren C-end multi-device session store initialized in-memory (tianquan.auth.redis.enabled=false)");
            return new InMemoryMultiDeviceSessionStore();
        }
        RedissonClient client = ensureRedissonClient(redis);
        ObjectMapper mapper = objectMapperProvider.getIfAvailable(this::zongrenObjectMapper);
        log.info("Zongren C-end multi-device session store connected to Redis (keyPrefix={})",
                zongrenProperties.getRedis().getSessionKeyPrefix());
        return new RedissonMultiDeviceSessionStore(client, mapper, zongrenProperties.getRedis().getSessionKeyPrefix());
    }

    @Bean
    public OtpStore otpStore(
            TianquanAuthProperties tianquanAuthProperties,
            ZongrenProperties zongrenProperties,
            ObjectProvider<ObjectMapper> objectMapperProvider
    ) {
        TianquanAuthProperties.RedisProperties redis = tianquanAuthProperties.getRedis();
        if (!redis.isEnabled()) {
            return new InMemoryOtpStore(zongrenProperties);
        }
        RedissonClient client = ensureRedissonClient(redis);
        ObjectMapper mapper = objectMapperProvider.getIfAvailable(this::zongrenObjectMapper);
        return new RedissonOtpStore(client, mapper, zongrenProperties);
    }

    private synchronized RedissonClient ensureRedissonClient(TianquanAuthProperties.RedisProperties redis) {
        if (this.zongrenRedissonClient != null && !this.zongrenRedissonClient.isShutdown()) {
            return this.zongrenRedissonClient;
        }
        Config config = new Config();
        String scheme = redis.isSsl() ? "rediss://" : "redis://";
        String address = scheme + redis.getHost().trim() + ":" + redis.getPort();
        TrustManagerFactory tmf = redis.isSsl() ? loadTrustManagerFactory(redis.getTrustCertPath()) : null;

        if (redis.isCluster()) {
            ClusterServersConfig cluster = config.useClusterServers()
                    .addNodeAddress(address)
                    .setScanInterval(5000)
                    .setMasterConnectionPoolSize(Math.max(2, redis.getPoolSize()))
                    .setMasterConnectionMinimumIdleSize(Math.max(1, redis.getMinIdleSize()))
                    .setSlaveConnectionPoolSize(Math.max(2, redis.getPoolSize()))
                    .setSlaveConnectionMinimumIdleSize(Math.max(1, redis.getMinIdleSize()))
                    .setConnectTimeout(5000)
                    .setTimeout(3000);
            if (redis.getUsername() != null && !redis.getUsername().isBlank()) {
                cluster.setUsername(redis.getUsername().trim());
            }
            if (redis.getPassword() != null && !redis.getPassword().isBlank()) {
                cluster.setPassword(redis.getPassword());
            }
            if (tmf != null) {
                config.setSslTrustManagerFactory(tmf);
            }
        } else {
            SingleServerConfig single = config.useSingleServer()
                    .setAddress(address)
                    .setConnectionPoolSize(Math.max(2, redis.getPoolSize()))
                    .setConnectionMinimumIdleSize(Math.max(1, redis.getMinIdleSize()))
                    .setConnectTimeout(5000)
                    .setTimeout(3000);
            if (redis.getUsername() != null && !redis.getUsername().isBlank()) {
                single.setUsername(redis.getUsername().trim());
            }
            if (redis.getPassword() != null && !redis.getPassword().isBlank()) {
                single.setPassword(redis.getPassword());
            }
            if (tmf != null) {
                config.setSslTrustManagerFactory(tmf);
            }
        }
        this.zongrenRedissonClient = Redisson.create(config);
        return this.zongrenRedissonClient;
    }

    private static TrustManagerFactory loadTrustManagerFactory(String certPath) {
        if (certPath == null || certPath.isBlank()) {
            return null;
        }
        Path p = Path.of(certPath.trim());
        if (!Files.isReadable(p)) {
            return null;
        }
        try {
            byte[] pem = Files.readAllBytes(p);
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            int idx = 0;
            for (Certificate cert : cf.generateCertificates(new ByteArrayInputStream(pem))) {
                ks.setCertificateEntry("zongren-redis-ca-" + (++idx), cert);
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            return tmf;
        } catch (Exception ex) {
            log.warn("Could not initialize Redis TLS TrustManagerFactory from {}: {}", certPath, ex.getMessage());
            return null;
        }
    }

    @PreDestroy
    public void shutdown() {
        if (this.zongrenRedissonClient != null && !this.zongrenRedissonClient.isShutdown()) {
            this.zongrenRedissonClient.shutdown();
        }
    }
}
