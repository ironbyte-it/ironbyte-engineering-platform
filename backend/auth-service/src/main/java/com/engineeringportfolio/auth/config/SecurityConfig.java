package com.engineeringportfolio.auth.config;

import com.engineeringportfolio.auth.dto.ApiErrorResponse;
import com.engineeringportfolio.auth.security.AuthRateLimitFilter;
import com.engineeringportfolio.auth.security.CsrfOriginFilter;
import com.engineeringportfolio.auth.security.JwtAuthenticationFilter;
import com.engineeringportfolio.auth.security.RateLimitService;
import com.engineeringportfolio.auth.service.AuthMetricsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Instant;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final AuthProperties properties;
    private final ObjectMapper objectMapper;

    public SecurityConfig(
            JwtAuthenticationFilter jwtAuthenticationFilter,
            AuthProperties properties,
            ObjectMapper objectMapper
    ) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    public RateLimitService rateLimitService(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            Environment environment
    ) {
        return new RateLimitService(redisTemplateProvider, environment);
    }

    @Bean
    public AuthRateLimitFilter authRateLimitFilter(
            RateLimitService rateLimitService,
            RateLimitProperties rateLimitProperties,
            ObjectMapper objectMapper,
            AuthMetricsService metrics
    ) {
        return new AuthRateLimitFilter(rateLimitService, rateLimitProperties, objectMapper, metrics);
    }

    @Bean
    public CsrfOriginFilter csrfOriginFilter(
            AuthProperties properties,
            Environment environment,
            ObjectMapper objectMapper
    ) {
        return new CsrfOriginFilter(properties, environment, objectMapper);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AuthRateLimitFilter rateLimitFilter,
            CsrfOriginFilter csrfOriginFilter
    ) throws Exception {
        http
                // Stateless JWT (Bearer) authentication is used everywhere except the cookie-based
                // refresh/logout endpoints, which are protected by CsrfOriginFilter (double-submit
                // CSRF token + Origin/Referer validation). Spring's session-based CSRF is designed for
                // HttpSession-backed cookie authentication and is incompatible with a stateless JWT
                // model, so it is intentionally disabled here. This is a deliberate compensating
                // control, not a blanket disabling of CSRF: see CsrfOriginFilter.
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) ->
                                writeErrorResponse(response, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                                        "Authentication is required to access this resource", request.getRequestURI()))
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                writeErrorResponse(response, HttpStatus.FORBIDDEN, "ACCESS_DENIED",
                                        "You do not have permission to perform this action", request.getRequestURI()))
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/auth/login",
                                "/api/v1/auth/register",
                                "/api/v1/auth/refresh",
                                "/api/v1/auth/logout"
                        ).permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/",
                                "/api/v1/auth/.well-known/jwks.json",
                                "/.well-known/jwks.json",
                                "/health/**",
                                "/actuator/health/**",
                                "/actuator/info",
                                "/v3/api-docs/**",
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/api-hub.html",
                                "/favicon.ico"
                        ).permitAll()
                        .requestMatchers("/api/v1/auth/admin/**", "/actuator/**").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(csrfOriginFilter, JwtAuthenticationFilter.class)
                .addFilterBefore(rateLimitFilter, CsrfOriginFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = properties.cors() != null && properties.cors().allowedOrigins() != null
                ? properties.cors().allowedOrigins()
                : List.of("http://localhost:4200", "http://localhost:4000");
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type",
                "X-Correlation-ID",
                "X-CSRF-Token"
        ));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    private void writeErrorResponse(
            HttpServletResponse response,
            HttpStatus status,
            String code,
            String message,
            String path
    ) throws java.io.IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiErrorResponse error = new ApiErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                code,
                message,
                path,
                List.of()
        );
        objectMapper.writeValue(response.getOutputStream(), error);
    }
}