package com.engineeringportfolio.gateway.config;

import jakarta.annotation.PostConstruct;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.List;
import java.util.Locale;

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
        validateRedis();
        validateGraphQl(properties.graphql());
        validateCors(properties.cors());
        validateGatewayRoutes(properties.gateway());
        GatewayProperties.SecurityConfig security = properties.security();
        validateHttpsUri(security != null ? security.jwksUri() : null,
                "app.security.jwks-uri");
        validateHttpsUri(security != null && security.jwt() != null ? security.jwt().issuer() : null,
                "app.security.jwt.issuer");
        if (security == null || security.jwt() == null
                || security.jwt().audience() == null || security.jwt().audience().isBlank()) {
            throw new IllegalStateException("app.security.jwt.audience is required in prod");
        }
        validateRateLimit(security != null ? security.rateLimit() : null);
    }

    private void validateRedis() {
        String host = environment.getProperty("spring.data.redis.host", "");
        String password = environment.getProperty("spring.data.redis.password", "");
        if (host == null || host.isBlank() || isLoopbackHost(host.trim())) {
            throw new IllegalStateException(
                    "spring.data.redis.host must be an explicit non-loopback host in prod");
        }
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("spring.data.redis.password is required in prod");
        }
    }

    private void validateGatewayRoutes(GatewayProperties.GatewayRouteConfig routes) {
        if (routes == null) {
            throw new IllegalStateException("app.gateway routes are required in prod");
        }
        validateServiceUri(routes.auth(), "app.gateway.auth");
        validateServiceUri(routes.portfolio(), "app.gateway.portfolio");
        validateServiceUri(routes.blog(), "app.gateway.blog");
        validateServiceUri(routes.media(), "app.gateway.media");
        validateServiceUri(routes.contact(), "app.gateway.contact");
        validateServiceUri(routes.analytics(), "app.gateway.analytics");
    }

    private static void validateServiceUri(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(propertyName + " is required in prod");
        }
        URI uri;
        try {
            uri = URI.create(value.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(propertyName + " must be a valid absolute http(s) URL in prod");
        }
        boolean supportedScheme = "https".equalsIgnoreCase(uri.getScheme())
                || "http".equalsIgnoreCase(uri.getScheme());
        if (!supportedScheme
                || uri.getHost() == null
                || uri.getUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null) {
            throw new IllegalStateException(
                    propertyName + " must be an absolute http(s) URL without credentials, query or fragment in prod");
        }
        if (isLoopbackHost(uri.getHost())) {
            throw new IllegalStateException(propertyName + " must not target localhost or loopback in prod");
        }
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
        if (isLoopbackHost(uri.getHost())) {
            throw new IllegalStateException(propertyName + " must not target localhost or loopback in prod");
        }
    }

    private static boolean isLoopbackHost(String host) {
        if (host == null) {
            return false;
        }
        String normalized = host.trim().toLowerCase(Locale.ROOT);
        while (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        return normalized.equals("localhost")
                || normalized.endsWith(".localhost")
                || normalized.equals("127.0.0.1")
                || normalized.startsWith("127.")
                || normalized.equals("0.0.0.0")
                || normalized.equals("::1")
                || normalized.equals("::")
                || normalized.equals("0:0:0:0:0:0:0:1")
                || normalized.startsWith("::ffff:127.");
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
