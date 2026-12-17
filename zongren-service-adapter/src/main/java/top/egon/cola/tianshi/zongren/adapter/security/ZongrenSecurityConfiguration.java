package top.egon.cola.tianshi.zongren.adapter.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;
import top.egon.cola.platform.tianquan.auth.starter.TianquanAuthProperties;
import top.egon.cola.platform.tianquan.auth.starter.TianquanJwtVerificationException;
import top.egon.cola.platform.tianquan.auth.starter.TianquanJwtVerifier;
import top.egon.cola.platform.tianquan.auth.starter.TianquanVerifiedJwtVO;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScopeAccessDeniedException;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScopeContext;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScopeProvider;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanMeDataScopeVO;
import top.egon.cola.tianshi.zongren.application.ZongrenAuthApplicationService;
import top.egon.cola.tianshi.zongren.common.ZongrenApiResponse;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.common.ZongrenI18n;
import top.egon.cola.tianshi.zongren.facade.dto.AdminActorPrincipal;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerPrincipal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class ZongrenSecurityConfiguration {

    public static final String AUTHORITY_CUSTOMER = "PLANE_CUSTOMER";
    public static final String AUTHORITY_ADMIN_STAFF = "PLANE_ADMIN_STAFF";
    public static final String AUTHORITY_INTERNAL_M2M = "PLANE_INTERNAL_M2M";

    @Bean
    public SecurityFilterChain zongrenSecurityFilterChain(
            HttpSecurity http,
            ZongrenAuthApplicationService zongrenAuthService,
            TianquanJwtVerifier tianquanJwtVerifier,
            TianquanAuthProperties tianquanAuthProperties,
            ObjectProvider<TianquanDataScopeProvider> dataScopeProvider,
            ObjectMapper objectMapper,
            Environment environment
    ) throws Exception {
        ZongrenRealmFilter realmFilter = new ZongrenRealmFilter(
                zongrenAuthService, tianquanJwtVerifier, tianquanAuthProperties, dataScopeProvider, objectMapper
        );
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource(environment)))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/oauth2/authorize").permitAll()
                        .requestMatchers(
                                "/error",
                                "/actuator/**",
                                "/v3/api-docs/**",
                                "/.well-known/**",
                                "/oauth2/jwks",
                                "/oauth2/token",
                                "/api/v1/zongren/app/auth/**"
                        ).permitAll()
                        .requestMatchers("/api/v1/zongren/admin/**").hasAuthority(AUTHORITY_ADMIN_STAFF)
                        .requestMatchers("/api/v1/zongren/internal/**").hasAuthority(AUTHORITY_INTERNAL_M2M)
                        .requestMatchers("/oauth2/authorize", "/api/v1/zongren/app/**").hasAuthority(AUTHORITY_CUSTOMER)
                        .anyRequest().authenticated()
                )
                .addFilterBefore(realmFilter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((req, resp, authEx) ->
                                writeApiError(req, resp, objectMapper, 401, resolveMissingAuthKey(req)))
                        .accessDeniedHandler((req, resp, deniedEx) -> {
                            if (deniedEx instanceof TianquanDataScopeAccessDeniedException) {
                                writeApiError(req, resp, objectMapper, 403, "err.forbidden");
                                return;
                            }
                            writeApiError(req, resp, objectMapper, 401, resolveMissingAuthKey(req));
                        })
                );
        return http.build();
    }

    private static CorsConfigurationSource corsConfigurationSource(Environment environment) {
        List<String> patterns = Binder.get(environment)
                .bind("zongren.cors.allowed-origin-patterns", Bindable.listOf(String.class))
                .orElse(List.of(
                        "https://*.stellar.k8s.internal.egon.top",
                        "http://127.0.0.1:*",
                        "http://localhost:*"
                ));
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.setAllowedOriginPatterns(patterns);
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "Accept-Language", "X-Requested-With"));
        cfg.setExposedHeaders(List.of("Location", "Cache-Control"));
        cfg.setAllowCredentials(true);
        cfg.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cfg);
        return source;
    }

    private static String resolveMissingAuthKey(HttpServletRequest req) {
        String uri = req.getRequestURI();
        if (uri != null && uri.startsWith("/api/v1/zongren/admin/")) {
            return "err.staff_auth_required";
        }
        if (uri != null && uri.startsWith("/api/v1/zongren/internal/")) {
            return "err.internal_auth_required";
        }
        return "err.customer_auth_required";
    }

    private static void writeApiError(
            HttpServletRequest req,
            HttpServletResponse resp,
            ObjectMapper objectMapper,
            int status,
            String messageKey
    ) throws IOException {
        String lang = req.getHeader(HttpHeaders.ACCEPT_LANGUAGE);
        String msg = ZongrenI18n.translate(lang, messageKey);
        resp.setStatus(status);
        resp.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resp.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(resp.getOutputStream(), ZongrenApiResponse.fail(status, msg));
    }

    static final class ZongrenRealmFilter extends OncePerRequestFilter {

        private final ZongrenAuthApplicationService zongrenAuthService;
        private final TianquanJwtVerifier tianquanJwtVerifier;
        private final TianquanAuthProperties tianquanAuthProperties;
        private final ObjectProvider<TianquanDataScopeProvider> dataScopeProvider;
        private final ObjectMapper objectMapper;

        ZongrenRealmFilter(
                ZongrenAuthApplicationService zongrenAuthService,
                TianquanJwtVerifier tianquanJwtVerifier,
                TianquanAuthProperties tianquanAuthProperties,
                ObjectProvider<TianquanDataScopeProvider> dataScopeProvider,
                ObjectMapper objectMapper
        ) {
            this.zongrenAuthService = zongrenAuthService;
            this.tianquanJwtVerifier = tianquanJwtVerifier;
            this.tianquanAuthProperties = tianquanAuthProperties;
            this.dataScopeProvider = dataScopeProvider;
            this.objectMapper = objectMapper;
        }

        @Override
        protected void doFilterInternal(
                HttpServletRequest req,
                HttpServletResponse resp,
                FilterChain chain
        ) throws ServletException, IOException {
            String header = req.getHeader(HttpHeaders.AUTHORIZATION);
            if (header == null || !header.startsWith("Bearer ")) {
                chain.doFilter(req, resp);
                return;
            }
            String token = header.substring(7).trim();
            if (token.isEmpty()) {
                chain.doFilter(req, resp);
                return;
            }

            String uri = req.getRequestURI() == null ? "" : req.getRequestURI();
            if (uri.startsWith("/api/v1/zongren/admin/")) {
                authenticateAdminStaff(req, resp, chain, token);
                return;
            }
            if (uri.startsWith("/api/v1/zongren/internal/")) {
                authenticateInternalM2m(req, resp, chain, token);
                return;
            }
            authenticateCustomerIfApplicable(req, resp, chain, uri, token);
        }

        private void authenticateAdminStaff(
                HttpServletRequest req,
                HttpServletResponse resp,
                FilterChain chain,
                String token
        ) throws IOException, ServletException {
            if (zongrenAuthService.isCustomerJwt(token)) {
                writeApiError(req, resp, objectMapper, 401, "err.staff_auth_required");
                return;
            }
            try {
                TianquanVerifiedJwtVO verified = verifyTianquanToken(token);
                if (verified.kind() != TianquanVerifiedJwtVO.TokenKind.USER_ACCESS) {
                    writeApiError(req, resp, objectMapper, 401, "err.staff_auth_required");
                    return;
                }
                AdminActorPrincipal actor = new AdminActorPrincipal(
                        verified.tenantId(),
                        verified.userId(),
                        verified.username(),
                        verified.superAdmin(),
                        false,
                        null,
                        verified.scopes()
                );
                var auth = UsernamePasswordAuthenticationToken.authenticated(
                        actor, token, List.of(new SimpleGrantedAuthority(AUTHORITY_ADMIN_STAFF))
                );
                SecurityContextHolder.getContext().setAuthentication(auth);

                TianquanMeDataScopeVO dataScope = null;
                if (TianquanDataScopeContext.currentActor() == null
                        && tianquanAuthProperties.getDataScope().isEnabled()) {
                    TianquanDataScopeProvider provider = dataScopeProvider.getIfAvailable();
                    if (provider != null) {
                        String appCode = tianquanAuthProperties.getDataScope().getAppCode();
                        try {
                            dataScope = provider.load(token, appCode).orElse(null);
                        } catch (RuntimeException ex) {
                            if (tianquanAuthProperties.getDataScope().isFailClosed()) {
                                log.warn("Failed to resolve Tianquan DataScope (failClosed=true): {}", ex.getMessage());
                                SecurityContextHolder.clearContext();
                                writeApiError(req, resp, objectMapper, 403, "err.forbidden");
                                return;
                            }
                            log.warn("Failed to resolve Tianquan DataScope (failClosed=false): {}", ex.getMessage());
                        }
                        if (dataScope == null && tianquanAuthProperties.getDataScope().isFailClosed()) {
                            SecurityContextHolder.clearContext();
                            writeApiError(req, resp, objectMapper, 403, "err.forbidden");
                            return;
                        }
                    }
                }
                if (dataScope != null) {
                    try (TianquanDataScopeContext.ScopeToken ignored = TianquanDataScopeContext.openActor(dataScope)) {
                        chain.doFilter(req, resp);
                    }
                } else {
                    chain.doFilter(req, resp);
                }
            } catch (TianquanJwtVerificationException ex) {
                writeApiError(req, resp, objectMapper, 401, "err.staff_auth_required");
            }
        }

        private void authenticateInternalM2m(
                HttpServletRequest req,
                HttpServletResponse resp,
                FilterChain chain,
                String token
        ) throws IOException, ServletException {
            if (zongrenAuthService.isCustomerJwt(token)) {
                writeApiError(req, resp, objectMapper, 401, "err.internal_auth_required");
                return;
            }
            try {
                TianquanVerifiedJwtVO verified = verifyTianquanToken(token);
                boolean allowed = verified.kind() == TianquanVerifiedJwtVO.TokenKind.SERVICE_ACCESS
                        || (verified.kind() == TianquanVerifiedJwtVO.TokenKind.USER_ACCESS && verified.superAdmin());
                if (!allowed) {
                    writeApiError(req, resp, objectMapper, 401, "err.internal_auth_required");
                    return;
                }
                AdminActorPrincipal actor = new AdminActorPrincipal(
                        verified.tenantId(),
                        verified.userId(),
                        verified.username(),
                        verified.superAdmin(),
                        verified.kind() == TianquanVerifiedJwtVO.TokenKind.SERVICE_ACCESS,
                        verified.clientId(),
                        verified.scopes()
                );
                var auth = UsernamePasswordAuthenticationToken.authenticated(
                        actor, token, List.of(new SimpleGrantedAuthority(AUTHORITY_INTERNAL_M2M))
                );
                SecurityContextHolder.getContext().setAuthentication(auth);
                chain.doFilter(req, resp);
            } catch (TianquanJwtVerificationException ex) {
                writeApiError(req, resp, objectMapper, 401, "err.internal_auth_required");
            }
        }

        private void authenticateCustomerIfApplicable(
                HttpServletRequest req,
                HttpServletResponse resp,
                FilterChain chain,
                String uri,
                String token
        ) throws IOException, ServletException {
            boolean optionalAuthEndpoint = uri.startsWith("/api/v1/zongren/app/auth/")
                    || ("GET".equalsIgnoreCase(req.getMethod()) && "/oauth2/authorize".equals(uri));
            if (!zongrenAuthService.isCustomerJwt(token)) {
                if (optionalAuthEndpoint) {
                    chain.doFilter(req, resp);
                    return;
                }
                writeApiError(req, resp, objectMapper, 401, "err.customer_auth_required");
                return;
            }
            try {
                CustomerPrincipal principal = zongrenAuthService.verifyCustomerAccessBearer(token);
                var auth = UsernamePasswordAuthenticationToken.authenticated(
                        principal, token, List.of(new SimpleGrantedAuthority(AUTHORITY_CUSTOMER))
                );
                SecurityContextHolder.getContext().setAuthentication(auth);
                chain.doFilter(req, resp);
            } catch (ZongrenBizException ex) {
                if (optionalAuthEndpoint) {
                    chain.doFilter(req, resp);
                    return;
                }
                writeApiError(req, resp, objectMapper, ex.getStatus(), ex.getMessageKey());
            }
        }

        private TianquanVerifiedJwtVO verifyTianquanToken(String token) {
            if (tianquanAuthProperties.getRedis().isEnabled()) {
                return tianquanJwtVerifier.verifyAccessToken(token);
            }
            return tianquanJwtVerifier.verifyAccessTokenSignatureOnly(token);
        }
    }
}
