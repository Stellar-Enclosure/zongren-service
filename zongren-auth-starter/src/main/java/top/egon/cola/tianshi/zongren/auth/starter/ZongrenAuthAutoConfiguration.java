package top.egon.cola.tianshi.zongren.auth.starter;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.ClusterServersConfig;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import javax.net.ssl.TrustManagerFactory;
import java.time.Clock;

@Slf4j
@AutoConfiguration
@EnableConfigurationProperties(ZongrenAuthProperties.class)
@ConditionalOnProperty(prefix = "zongren.auth", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ZongrenAuthAutoConfiguration {

    @Bean("zongrenSessionChecker")
    @ConditionalOnMissingBean(ZongrenSessionChecker.class)
    public ZongrenSessionChecker zongrenSessionChecker(
            ZongrenAuthProperties properties,
            ObjectProvider<ObjectMapper> objectMapperProvider
    ) {
        ZongrenAuthProperties.RedisProperties redis = properties.getRedis();
        if (!redis.isEnabled()) {
            log.info("ZongrenAuth session checker initialized as stateless (zongren.auth.redis.enabled=false)");
            return ZongrenSessionChecker.ALWAYS_ACTIVE;
        }
        ObjectMapper mapper = objectMapperProvider.getIfUnique(
                () -> objectMapperProvider.orderedStream().findFirst().orElseGet(ObjectMapper::new)
        );
        RedissonClient client = createDedicatedRedisson(redis);
        log.info("ZongrenAuth session checker connected to Redis (cluster={}, ssl={}, host={}:{}, keyPrefix={})",
                redis.isCluster(), redis.isSsl(), redis.getHost(), redis.getPort(), redis.getKeyPrefix());
        return new RedissonZongrenSessionChecker(client, mapper, redis.getKeyPrefix(), true);
    }

    @Bean("zongrenJwksKeySource")
    @ConditionalOnMissingBean(ZongrenJwksKeySource.class)
    public ZongrenJwksKeySource zongrenJwksKeySource(ZongrenAuthProperties properties) {
        return ZongrenJwksKeySource.http(properties.getJwksUri(), properties.getTrustCertPath());
    }

    @Bean("zongrenCustomerJwtVerifier")
    @ConditionalOnMissingBean(ZongrenCustomerJwtVerifier.class)
    public ZongrenCustomerJwtVerifier zongrenCustomerJwtVerifier(
            ZongrenAuthProperties properties,
            ZongrenJwksKeySource keySource,
            ZongrenSessionChecker sessionChecker,
            ObjectProvider<Clock> clockProvider
    ) {
        Clock clock = clockProvider.getIfUnique(Clock::systemUTC);
        return new ZongrenCustomerJwtVerifier(properties, keySource, sessionChecker, clock);
    }

    private static RedissonClient createDedicatedRedisson(ZongrenAuthProperties.RedisProperties redis) {
        Config config = new Config();
        String scheme = redis.isSsl() ? "rediss://" : "redis://";
        String address = scheme + redis.getHost().trim() + ":" + redis.getPort();
        TrustManagerFactory tmf = redis.isSsl()
                ? ZongrenJwksKeySource.loadTrustManagerFactory(redis.getTrustCertPath())
                : null;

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
        return Redisson.create(config);
    }
}
