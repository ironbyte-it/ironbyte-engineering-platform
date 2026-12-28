package com.engineeringportfolio.gateway.config;

import jakarta.annotation.PostConstruct;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.List;

/**
 * Échoue rapidement au démarrage lorsque le profil {@code prod} est actif avec une
 * configuration de sécurité dangereuse ou incomplète (introspection GraphQL activée,
 * CORS permissif ou absent, JWKS non HTTPS, rate limiting désactivé).
 *
 * <p>Les profils {@code local}/{@code test} ne sont pas contrôlés afin de conserver
 * des valeurs de développement pratiques.
 */
@Component
public class ProductionSecurityValidator {

    static final int HARD_MAX_QUERY_DEPTH = 10;
    static final int HARD_MAX_QUERY_COMPLEXITY = 500;

    private final Environment environment;
    private final GatewayProperties properties;

    public ProductionSecurityValidator(Environment environment, GatewayProperties properties) {
        this.environment = environment;
        this.properties = properties;
    }

    @PostConstruct
    public void validateIfProduction() {
        if (!environment.acceptsProfiles(Profiles.of("prod"))) {
            return;
        }
        validateProductionSettings();
    }

    public void validateProductionSettings() {
        validateGraphQl(properties.graphql());
        validateCors(properties.cors());
        validateHttpsUri(properties.security() != null ? properties.security().jwksUri() : null,
                "app.security.jwks-uri");
        validateRateLimit(properties.security() != null ? properties.security().rateLimit() : null);
    }

    private void validateGraphQl(GatewayProperties.GraphQlConfig graphql) {
        if (graphql == null) {
            throw new IllegalStateException("app.graphql configuration is required in prod");
        }
        if (graphql.introspectionEnabled()) {
            throw new IllegalStateException("app.graphql.introspection-enabled must be false in prod");
        }
        if (graphql.maxQueryDepth() < 1 || graphql.maxQueryDepth() > HARD_MAX_QUERY_DEPTH) {
            throw new IllegalStateException(
                    "app.graphql.max-query-depth must be between 1 and " + HARD_MAX_QUERY_DEPTH + " in prod");
        }
        if (graphql.maxQueryComplexity() < 1 || graphql.maxQueryComplexity() > HARD_MAX_QUERY_COMPLEXITY) {
            throw new IllegalStateException(
                    "app.graphql.max-query-complexity must be between 1 and " + HARD_MAX_QUERY_COMPLEXITY + " in prod");
        }
        if (graphql.cacheEnabled() && graphql.cacheTtlSeconds() <= 0) {
            throw new IllegalStateException(
                    "app.graphql.cache-ttl-seconds must be positive when the GraphQL cache is enabled in prod");
        }
    }

    private void validateCors(GatewayProperties.CorsConfig cors) {
        List<String> origins = cors != null && cors.allowedOrigins() != null
                ? cors.allowedOrigins().stream()
                .filter(origin -> origin != null && !origin.isBlank())
                .map(String::trim)
                .toList()
                : List.of();
        if (origins.isEmpty()) {
            throw new IllegalStateException(
                    "app.cors.allowed-origins must define at least one exact https origin in prod");
        }
        for (String origin : origins) {
            if (origin.contains("*")) {
                throw new IllegalStateException(
                        "app.cors.allowed-origins must contain exact origins (wildcards are forbidden) in prod");
            }
            URI uri;
            try {
                uri = URI.create(origin);
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException("Invalid CORS origin in prod: " + origin);
            }
            boolean hasPath = uri.getRawPath() != null && !uri.getRawPath().isEmpty() && !"/".equals(uri.getRawPath());
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getHost() == null
                    || uri.getUserInfo() != null
                    || uri.getRawQuery() != null
                    || uri.getRawFragment() != null
                    || hasPath) {
                throw new IllegalStateException(
                        "app.cors.allowed-origins must contain exact https origins without path in prod: " + origin);
            }
        }
    }

    private static void validateHttpsUri(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(propertyName + " is required in prod");
        }
        URI uri;
        try {
            uri = URI.create(value.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(propertyName + " must be a valid https URL in prod");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null
                || uri.getUserInfo() != null) {
            throw new IllegalStateException(propertyName + " must be an absolute https URL without credentials in prod");
        }
    }

    private static void validateRateLimit(GatewayProperties.SecurityConfig.RateLimitConfig rateLimit) {
        if (rateLimit == null) {
            throw new IllegalStateException("app.security.rate-limit configuration is required in prod");
        }
        if (rateLimit.loginPerMinute() <= 0
                || rateLimit.registerPerMinute() <= 0
                || rateLimit.refreshPerMinute() <= 0
                || rateLimit.defaultPerMinute() <= 0) {
            throw new IllegalStateException(
                    "app.security.rate-limit.*-per-minute must all be strictly positive in prod");
        }
    }
}
