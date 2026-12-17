package top.egon.cola.tianshi.zongren.auth.starter;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@FunctionalInterface
public interface ZongrenJwksKeySource {

    Map<String, RSAPublicKey> loadKeys() throws Exception;

    static ZongrenJwksKeySource http(String jwksUri, String trustCertPath) {
        HttpClient client = buildHttpClient(trustCertPath);
        return () -> {
            if (jwksUri == null || jwksUri.isBlank()) {
                return Map.of();
            }
            HttpRequest request = HttpRequest.newBuilder(URI.create(jwksUri.trim()))
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("JWKS endpoint returned HTTP " + response.statusCode());
            }
            JWKSet jwkSet = JWKSet.parse(response.body());
            Map<String, RSAPublicKey> keys = new LinkedHashMap<>();
            for (JWK jwk : jwkSet.getKeys()) {
                if (jwk instanceof RSAKey rsaKey && rsaKey.getKeyID() != null && !rsaKey.getKeyID().isBlank()) {
                    keys.put(rsaKey.getKeyID(), rsaKey.toRSAPublicKey());
                }
            }
            return Map.copyOf(keys);
        };
    }

    private static HttpClient buildHttpClient(String trustCertPath) {
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER);
        SSLContext sslContext = loadSslContext(trustCertPath);
        if (sslContext != null) {
            builder.sslContext(sslContext);
        }
        return builder.build();
    }

    static SSLContext loadSslContext(String trustCertPath) {
        TrustManagerFactory tmf = loadTrustManagerFactory(trustCertPath);
        if (tmf == null) {
            return null;
        }
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, tmf.getTrustManagers(), null);
            return ctx;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to initialize TLS SSLContext from " + trustCertPath, ex);
        }
    }

    static TrustManagerFactory loadTrustManagerFactory(String trustCertPath) {
        if (trustCertPath == null || trustCertPath.isBlank()) {
            return null;
        }
        Path path = Path.of(trustCertPath.trim());
        if (!Files.isRegularFile(path)) {
            return null;
        }
        try {
            byte[] pemBytes = Files.readAllBytes(path);
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            int idx = 0;
            for (Certificate cert : cf.generateCertificates(new ByteArrayInputStream(pemBytes))) {
                ks.setCertificateEntry("zongren-ca-" + (++idx), cert);
            }
            if (idx == 0) {
                return null;
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            return tmf;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to load CA certificate from " + trustCertPath, ex);
        }
    }
}
