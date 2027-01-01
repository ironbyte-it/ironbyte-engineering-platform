package com.engineeringportfolio.gateway.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Valide que les propriétés de configuration du gateway sont correctement typées et
 * que les valeurs par défaut sont cohérentes.
 */
class GatewayPropertiesTest {

    @Test
    void gatewayRoutesHoldExpectedValues() {
        GatewayProperties props = new GatewayProperties(
                new GatewayProperties.GatewayRouteConfig(
                        "http://auth-service:8081",
                        "http://portfolio-service:8082",
                        "http://blog-service:8083",
                        "http://media-service:8084",
                        "http://contact-service:8085",
                        "http://analytics-service:8086"
                ),
                new GatewayProperties.SecurityConfig(
                        "https://auth-service.example.test/api/v1/auth/.well-known/jwks.json",
                        new GatewayProperties.SecurityConfig.JwtConfig(
                                "https://issuer.example.test", "engineering-portfolio-api"),
                        new GatewayProperties.SecurityConfig.RateLimitConfig(20, 10, 30, 100, false, List.of("127.0.0.1", "::1"))
                ),
                new GatewayProperties.CorsConfig(List.of("https://portfolio.example.test")),
                new GatewayProperties.GraphQlConfig(6, 150, false, true, 60)
        );

        GatewayProperties.GatewayRouteConfig routes = props.gateway();
        assertThat(routes.auth()).isEqualTo("http://auth-service:8081");
        assertThat(routes.portfolio()).isEqualTo("http://portfolio-service:8082");
        assertThat(routes.blog()).isEqualTo("http://blog-service:8083");
        assertThat(routes.media()).isEqualTo("http://media-service:8084");
        assertThat(routes.contact()).isEqualTo("http://contact-service:8085");
        assertThat(routes.analytics()).isEqualTo("http://analytics-service:8086");

        assertThat(props.security().jwksUri()).startsWith("https://");
        assertThat(props.security().jwt().issuer()).isEqualTo("https://issuer.example.test");
        assertThat(props.security().jwt().audience()).isEqualTo("engineering-portfolio-api");
        assertThat(props.security().rateLimit().loginPerMinute()).isEqualTo(20);
        assertThat(props.security().rateLimit().registerPerMinute()).isEqualTo(10);
        assertThat(props.security().rateLimit().refreshPerMinute()).isEqualTo(30);
        assertThat(props.security().rateLimit().defaultPerMinute()).isEqualTo(100);
        assertThat(props.security().rateLimit().trustedProxies()).contains("127.0.0.1");

        assertThat(props.cors().allowedOrigins()).contains("https://portfolio.example.test");
        assertThat(props.graphql().maxQueryDepth()).isEqualTo(6);
        assertThat(props.graphql().maxQueryComplexity()).isEqualTo(150);
        assertThat(props.graphql().introspectionEnabled()).isFalse();
        assertThat(props.graphql().cacheEnabled()).isTrue();
        assertThat(props.graphql().cacheTtlSeconds()).isEqualTo(60);
    }
}
