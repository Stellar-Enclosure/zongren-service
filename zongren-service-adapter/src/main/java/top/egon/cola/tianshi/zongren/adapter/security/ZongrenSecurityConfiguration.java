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
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;
import top.egon.cola.platform.tianquan.auth.starter.TianquanAuthProperties;
import top.egon.cola.platform.tianquan.auth.starter.TianquanCustomerClaimsVO;
import top.egon.cola.platform.tianquan.auth.starter.TianquanJwtAuthenticationConverter;
import top.egon.cola.platform.tianquan.auth.starter.TianquanJwtAuthenticationToken;
import top.egon.cola.platform.tianquan.auth.starter.TianquanVerifiedJwtVO;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScopeAccessDeniedException;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScopeContext;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScopeProvider;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanMeDataScopeVO;
import top.egon.cola.tianshi.zongren.application.ZongrenCustomerApplicationService;
import top.egon.cola.tianshi.zongren.common.ZongrenApiResponse;
import top.egon.cola.tianshi.zongren.common.ZongrenI18n;
import top.egon.cola.tianshi.zongren.facade.dto.AdminActorPrincipal;
import top.egon.cola.tianshi.zongren.facade.dto.CustomerPrincipal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;

@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class ZongrenSecurityConfiguration {

    @Bean
    public SecurityFilterChain zongrenSecurityFilterChain(
            HttpSecurity http,
            JwtDecoder tianquanJwtDecoder,
            TianquanJwtAuthenticationConverter tianquanJwtAuthenticationConverter,
            TianquanAuthProperties tianquanAuthProperties,
            ObjectProvider<TianquanDataScopeProvider> dataScopeProvider,
            ZongrenCustomerApplicationService customerService,
            ObjectMapper objectMapper,
            Environment environment
    ) throws Exception {
        AuthenticationEntryPoint authEntryPoint = (req, resp, authEx) ->
                writeApiError(req, resp, objectMapper, 401, resolveMissingAuthKey(req));
        AccessDeniedHandler deniedHandler = (req, resp, deniedEx) -> {
            if (deniedEx instanceof TianquanDataScopeAccessDeniedException || hasRequiredPlaneAuthority(req)) {
                writeApiError(req, resp, objectMapper, 403, "err.forbidden");
                return;
            }
            writeApiError(req, resp, objectMapper, 401, resolveMissingAuthKey(req));
        };

        ZongrenPrincipalAndDataScopeFilter postBearerFilter = new ZongrenPrincipalAndDataScopeFilter(
                tianquanAuthProperties, dataScopeProvider, customerService, objectMapper
        );

        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource(environment)))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt
                                .decoder(tianquanJwtDecoder)
                                .jwtAuthenticationConverter(tianquanJwtAuthenticationConverter))
                        .authenticationEntryPoint(authEntryPoint)
                        .accessDeniedHandler(deniedHandler)
                )
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/error", "/actuator/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/api/v1/zongren/admin/**").hasRole("TQ_WORKFORCE")
                        .requestMatchers("/api/v1/zongren/internal/**").hasRole("TQ_M2M")
                        .requestMatchers("/api/v1/zongren/app/**").hasRole("TQ_CUSTOMER")
                        .anyRequest().authenticated()
                )
                .addFilterAfter(postBearerFilter, BearerTokenAuthenticationFilter.class)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authEntryPoint)
                        .accessDeniedHandler(deniedHandler)
                );
        return http.build();
    }

    private static boolean hasRequiredPlaneAuthority(HttpServletRequest req) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return false;
        }
        String uri = req.getRequestURI();
        String expectedRole;
        if (uri != null && uri.startsWith("/api/v1/zongren/admin/")) {
            expectedRole = TianquanJwtAuthenticationConverter.ROLE_TQ_WORKFORCE;
        } else if (uri != null && uri.startsWith("/api/v1/zongren/internal/")) {
            expectedRole = TianquanJwtAuthenticationConverter.ROLE_TQ_M2M;
        } else if (uri != null && uri.startsWith("/api/v1/zongren/app/")) {
            expectedRole = TianquanJwtAuthenticationConverter.ROLE_TQ_CUSTOMER;
        } else {
            return false;
        }
        for (GrantedAuthority authority : auth.getAuthorities()) {
            if (expectedRole.equals(authority.getAuthority())) {
                return true;
            }
        }
        return false;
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

    static final class ZongrenPrincipalAndDataScopeFilter extends OncePerRequestFilter {

        private final TianquanAuthProperties tianquanAuthProperties;
        private final ObjectProvider<TianquanDataScopeProvider> dataScopeProvider;
        private final ZongrenCustomerApplicationService customerService;
        private final ObjectMapper objectMapper;

        ZongrenPrincipalAndDataScopeFilter(
                TianquanAuthProperties tianquanAuthProperties,
                ObjectProvider<TianquanDataScopeProvider> dataScopeProvider,
                ZongrenCustomerApplicationService customerService,
                ObjectMapper objectMapper
        ) {
            this.tianquanAuthProperties = tianquanAuthProperties;
            this.dataScopeProvider = dataScopeProvider;
            this.customerService = customerService;
            this.objectMapper = objectMapper;
        }

        @Override
        protected void doFilterInternal(
                HttpServletRequest req,
                HttpServletResponse resp,
                FilterChain chain
        ) throws ServletException, IOException {
            Authentication current = SecurityContextHolder.getContext().getAuthentication();
            if (!(current instanceof TianquanJwtAuthenticationToken tqAuth)) {
                chain.doFilter(req, resp);
                return;
            }

            TianquanVerifiedJwtVO verified = tqAuth.getVerifiedJwt();
            Collection<GrantedAuthority> authorities = tqAuth.getAuthorities();
            String rawToken = tqAuth.getToken().getTokenValue();
            String uri = req.getRequestURI() == null ? "" : req.getRequestURI();

            if (verified.kind() == TianquanVerifiedJwtVO.TokenKind.CUSTOMER_ACCESS && verified.customer() != null) {
                TianquanCustomerClaimsVO cust = verified.customer();
                long tenantId = verified.tenantId() != null && verified.tenantId() > 0L ? verified.tenantId() : 1L;
                if (uri.startsWith("/api/v1/zongren/app/") && customerService.isCustomerFrozen(tenantId, cust.customerId())) {
                    SecurityContextHolder.clearContext();
                    writeApiError(req, resp, objectMapper, 401, "err.session_revoked");
                    return;
                }
                String customerNo = tqAuth.getToken().getClaimAsString("cno");
                CustomerPrincipal principal = new CustomerPrincipal(
                        tenantId,
                        cust.customerId(),
                        customerNo == null ? "" : customerNo,
                        cust.email(),
                        cust.phone(),
                        cust.nickname(),
                        cust.eduVerified(),
                        cust.appCode(),
                        verified.channel(),
                        cust.deviceId(),
                        verified.sessionId(),
                        verified.jti()
                );
                SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(principal, rawToken, authorities)
                );
                chain.doFilter(req, resp);
                return;
            }

            if (verified.kind() == TianquanVerifiedJwtVO.TokenKind.SERVICE_ACCESS) {
                AdminActorPrincipal actor = new AdminActorPrincipal(
                        verified.tenantId(),
                        null,
                        verified.clientId(),
                        false,
                        true,
                        verified.clientId(),
                        verified.scopes()
                );
                SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(actor, rawToken, authorities)
                );
                chain.doFilter(req, resp);
                return;
            }

            if (verified.kind() == TianquanVerifiedJwtVO.TokenKind.USER_ACCESS) {
                AdminActorPrincipal actor = new AdminActorPrincipal(
                        verified.tenantId(),
                        verified.userId(),
                        verified.username(),
                        verified.superAdmin(),
                        false,
                        null,
                        verified.scopes()
                );
                SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(actor, rawToken, authorities)
                );

                if (!uri.startsWith("/api/v1/zongren/admin/")) {
                    chain.doFilter(req, resp);
                    return;
                }

                TianquanMeDataScopeVO dataScope = null;
                if (TianquanDataScopeContext.currentActor() == null
                        && tianquanAuthProperties.getDataScope().isEnabled()) {
                    TianquanDataScopeProvider provider = dataScopeProvider.getIfAvailable();
                    if (provider != null) {
                        String appCode = tianquanAuthProperties.getDataScope().getAppCode();
                        try {
                            dataScope = provider.load(rawToken, appCode).orElse(null);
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
                try {
                    if (dataScope != null) {
                        try (TianquanDataScopeContext.ScopeToken ignored = TianquanDataScopeContext.openActor(dataScope)) {
                            chain.doFilter(req, resp);
                        }
                    } else {
                        chain.doFilter(req, resp);
                    }
                } finally {
                    TianquanDataScopeContext.clear();
                }
                return;
            }

            chain.doFilter(req, resp);
        }
    }
}
