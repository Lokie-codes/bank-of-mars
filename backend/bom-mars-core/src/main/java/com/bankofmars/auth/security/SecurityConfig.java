package com.bankofmars.auth.security;

import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.shared.error.ErrorResponse;
import com.bankofmars.shared.web.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${bom.cors.allowed-origins:}")
            String allowedOriginsCsv) {
        CorsConfiguration cfg = new CorsConfiguration();
        List<String> origins = Arrays.stream(allowedOriginsCsv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        cfg.setAllowedOrigins(origins);
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("*"));
        cfg.setExposedHeaders(List.of("X-Trace-Id", "X-RateLimit-Remaining", "Retry-After", "ETag", "traceparent"));
        cfg.setAllowCredentials(!origins.isEmpty());
        cfg.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cfg);
        return source;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthFilter jwtAuthFilter,
            ObjectMapper objectMapper,
            @Value("${bom.security.expose-prometheus-publicly:false}") boolean exposePrometheusPublicly)
            throws Exception {
        return http
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .headers(headers -> headers
                        .cacheControl(cache -> cache.disable())
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(ref -> ref.policy(ReferrerPolicy.NO_REFERRER))
                        .permissionsPolicyHeader(p -> p.policy("camera=(), microphone=(), geolocation=()"))
                        .httpStrictTransportSecurity(hsts -> hsts
                                .includeSubDomains(true)
                                .maxAgeInSeconds(31_536_000)))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(
                            "/actuator/health/**",
                            "/actuator/info",
                            "/swagger-ui.html",
                            "/swagger-ui/**",
                            "/v3/api-docs",
                            "/v3/api-docs/**",
                            "/api/v1/status",
                            "/api/v1/time/now",
                            "/api/v1/earth-link/status",
                            "/api/v1/earth-link/conjunction",
                            "/api/v1/track/**",
                            "/api/v1/auth/register",
                            "/api/v1/auth/login",
                            "/api/v1/auth/refresh",
                            "/internal/wire/**"
                    ).permitAll();
                    if (exposePrometheusPublicly) {
                        auth.requestMatchers("/actuator/prometheus").permitAll();
                    } else {
                        auth.requestMatchers("/actuator/prometheus").hasAnyRole("OPS", "ADMIN", "AUDITOR");
                    }
                    auth.requestMatchers(
                            "/api/v1/admin/**",
                            "/api/v1/analytics/**",
                            "/api/v1/logs",
                            "/api/v1/audit"
                    ).hasAnyRole("OPS", "ADMIN", "AUDITOR")
                            .anyRequest().authenticated();
                })
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((req, res, e) -> writeError(res, objectMapper, ErrorCode.UNAUTHORIZED, "Authentication required"))
                        .accessDeniedHandler((req, res, e) -> writeError(res, objectMapper, ErrorCode.FORBIDDEN, "Access denied")))
                .addFilterBefore(noStoreSensitiveFilter(), UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    private static OncePerRequestFilter noStoreSensitiveFilter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                    throws ServletException, IOException {
                String path = req.getRequestURI();
                if (path != null && (path.startsWith("/api/v1/auth/")
                        || path.startsWith("/api/v1/accounts")
                        || path.startsWith("/api/v1/funding-instruments")
                        || path.startsWith("/api/v1/transfers")
                        || path.startsWith("/api/v1/notifications")
                        || path.startsWith("/api/v1/admin")
                        || path.startsWith("/api/v1/audit")
                        || path.startsWith("/api/v1/logs"))) {
                    res.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
                    res.setHeader("Pragma", "no-cache");
                }
                chain.doFilter(req, res);
            }
        };
    }

    private static void writeError(
            HttpServletResponse response, ObjectMapper mapper, ErrorCode code, String message) throws IOException {
        response.setStatus(code.httpStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ErrorResponse body = ErrorResponse.of(code, message, TraceContext.currentTraceId());
        mapper.writeValue(response.getWriter(), body);
    }
}
