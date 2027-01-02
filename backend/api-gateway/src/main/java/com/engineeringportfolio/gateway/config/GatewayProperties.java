package com.engineeringportfolio.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;

/**
 * Typed configuration properties for the API Gateway, prefixed with {@code app}.
 *
 * <p>All values are injected from environment variables or YAML profiles. No hardcoded
 * secrets or production credentials are stored here.
 */
@ConfigurationProperties(prefix = "app")
public record GatewayProperties(
        GatewayRouteConfig gateway,
        SecurityConfig security,
        CorsConfig cors,
        GraphQlConfig graphql
) {

    /** External service routes used by Spring Cloud Gateway. */
    public record GatewayRouteConfig(
            String auth,
            String portfolio,
            String blog,
            String media,
            String contact,
            String analytics
    ) {}

    /** Security settings: JWKS URI, expected JWT issuer and rate limiting. */
    public record SecurityConfig(
            String jwksUri,
            JwtConfig jwt,
            RateLimitConfig rateLimit
    ) {
        /** Expected JWT issuer ({@code iss}) and audience ({@code aud}). Audience is mandatory in prod. */
        public record JwtConfig(String issuer, String audience) {}

        public record RateLimitConfig(
                int loginPerMinute,
                int registerPerMinute,
                int refreshPerMinute,
                int defaultPerMinute,
                boolean trustForwardedHeaders,
                List<String> trustedProxies
        ) {}
    }

    /** CORS allowed origins. */
    public record CorsConfig(List<String> allowedOrigins) {}

    /** GraphQL security limits and public-query cache policy. */
    public record GraphQlConfig(
            int maxQueryDepth,
            int maxQueryComplexity,
            boolean introspectionEnabled,
            boolean cacheEnabled,
            int cacheTtlSeconds
    ) {}
}
