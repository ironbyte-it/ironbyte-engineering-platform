package com.engineeringportfolio.gateway.security;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityConfigTest {

    private static GatewayProperties propertiesWithOrigins(List<String> origins) {
        return new GatewayProperties(
                null,
                null,
                new GatewayProperties.CorsConfig(origins),
                null
        );
    }

    @Test
    void corsUsesExactOriginsFromConfigurationWithCredentials() {
        SecurityConfig securityConfig = new SecurityConfig();
        CorsConfigurationSource source = securityConfig.corsConfigurationSource(
                propertiesWithOrigins(List.of(" https://portfolio.example.com ", "", "https://admin.example.com")));

        CorsConfiguration cors = source.getCorsConfiguration(MockServerWebExchange.from(
                MockServerHttpRequest.get("http://localhost/api/v1/auth/login").build()));

        assertThat(cors).isNotNull();
        assertThat(cors.getAllowedOrigins()).containsExactly(
                "https://portfolio.example.com", "https://admin.example.com");
        assertThat(cors.getAllowedOrigins()).doesNotContain("*");
        assertThat(cors.getAllowCredentials()).isTrue();
        assertThat(cors.getExposedHeaders()).contains("Retry-After", "X-Correlation-ID");
        assertThat(cors.getAllowedHeaders()).contains("Authorization", "X-Correlation-ID", "X-CSRF-Token");
    }

    @Test
    void corsRejectsWildcardOriginWhenCredentialsAreEnabled() {
        SecurityConfig securityConfig = new SecurityConfig();

        assertThatThrownBy(() -> securityConfig.corsConfigurationSource(
                propertiesWithOrigins(List.of("https://*.example.com"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("exact origins");
    }

    @Test
    void corsWithNoConfiguredOriginsAllowsNoOrigin() {
        SecurityConfig securityConfig = new SecurityConfig();
        CorsConfigurationSource source = securityConfig.corsConfigurationSource(propertiesWithOrigins(List.of()));

        CorsConfiguration cors = source.getCorsConfiguration(MockServerWebExchange.from(
                MockServerHttpRequest.get("http://localhost/api/v1/auth/login").build()));

        assertThat(cors).isNotNull();
        assertThat(cors.getAllowedOrigins()).isEmpty();
    }
}
