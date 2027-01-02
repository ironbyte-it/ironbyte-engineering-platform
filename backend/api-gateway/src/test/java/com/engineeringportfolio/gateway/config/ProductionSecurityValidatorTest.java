package com.engineeringportfolio.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionSecurityValidatorTest {

    private static GatewayProperties.GatewayRouteConfig validRoutes() {
        return new GatewayProperties.GatewayRouteConfig(
                "https://auth.internal.example",
                "https://portfolio.internal.example",
                "https://blog.internal.example",
                "https://media.internal.example",
                "https://contact.internal.example",
                "https://analytics.internal.example"
        );
    }

    private static GatewayProperties props(GatewayProperties.GraphQlConfig graphql,
                                           GatewayProperties.CorsConfig cors,
                                           GatewayProperties.SecurityConfig security) {
        return props(validRoutes(), graphql, cors, security);
    }

    private static GatewayProperties props(GatewayProperties.GatewayRouteConfig gateway,
                                           GatewayProperties.GraphQlConfig graphql,
                                           GatewayProperties.CorsConfig cors,
                                           GatewayProperties.SecurityConfig security) {
        return new GatewayProperties(gateway, security, cors, graphql);
    }

    private static GatewayProperties.SecurityConfig security(String jwksUri,
                                                            String issuer,
                                                            GatewayProperties.SecurityConfig.RateLimitConfig rateLimit) {
        return new GatewayProperties.SecurityConfig(
                jwksUri,
                new GatewayProperties.SecurityConfig.JwtConfig(issuer, "engineering-portfolio-api"),
                rateLimit
        );
    }

    private static GatewayProperties.SecurityConfig validSecurity() {
        return security(
                "https://auth-service.example.com/api/v1/auth/.well-known/jwks.json",
                "https://issuer.example.com",
                new GatewayProperties.SecurityConfig.RateLimitConfig(20, 10, 30, 100, false, List.of("127.0.0.1"))
        );
    }

    private static GatewayProperties.GraphQlConfig validGraphql() {
        return new GatewayProperties.GraphQlConfig(6, 150, false, true, 60);
    }

    private static GatewayProperties.CorsConfig validCors() {
        return new GatewayProperties.CorsConfig(List.of("https://portfolio.example.com", "https://admin.example.com"));
    }

    private static GatewayProperties validProperties() {
        return props(validGraphql(), validCors(), validSecurity());
    }

    private static MockEnvironment prodEnvironment() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");
        environment.setProperty("spring.data.redis.host", "redis.internal.example");
        environment.setProperty("spring.data.redis.password", "StrongProdRedisPass!2026");
        return environment;
    }

    private static void assertRejected(GatewayProperties properties, String expectedMessagePart) {
        ProductionSecurityValidator validator = new ProductionSecurityValidator(prodEnvironment(), properties);
        assertThatThrownBy(validator::validateIfProduction)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(expectedMessagePart);
    }

    @Test
    void nonProdProfilesAreNotValidated() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("local");
        GatewayProperties insecure = props(
                new GatewayProperties.GraphQlConfig(100, 10000, true, true, 0),
                new GatewayProperties.CorsConfig(List.of("*")),
                new GatewayProperties.SecurityConfig("http://localhost:8081/jwks",
                        null,
                        new GatewayProperties.SecurityConfig.RateLimitConfig(0, 0, 0, 0, false, List.of()))
        );
        ProductionSecurityValidator validator = new ProductionSecurityValidator(environment, insecure);

        assertThatCode(validator::validateIfProduction).doesNotThrowAnyException();
    }

    @Test
    void validProdConfigurationPasses() {
        ProductionSecurityValidator validator = new ProductionSecurityValidator(prodEnvironment(), validProperties());

        assertThatCode(validator::validateIfProduction).doesNotThrowAnyException();
    }

    @Test
    void prodRejectsEnabledIntrospection() {
        GatewayProperties invalid = props(
                new GatewayProperties.GraphQlConfig(6, 150, true, true, 60), validCors(), validSecurity());

        assertRejected(invalid, "introspection-enabled must be false");
    }

    @Test
    void prodRejectsMissingOrExcessiveGraphQlLimits() {
        assertRejected(props(
                new GatewayProperties.GraphQlConfig(0, 150, false, true, 60), validCors(), validSecurity()),
                "max-query-depth");
        assertRejected(props(
                new GatewayProperties.GraphQlConfig(50, 150, false, true, 60), validCors(), validSecurity()),
                "max-query-depth");
        assertRejected(props(
                new GatewayProperties.GraphQlConfig(6, 0, false, true, 60), validCors(), validSecurity()),
                "max-query-complexity");
        assertRejected(props(
                new GatewayProperties.GraphQlConfig(6, 100_000, false, true, 60), validCors(), validSecurity()),
                "max-query-complexity");
        assertRejected(props(
                new GatewayProperties.GraphQlConfig(6, 150, false, true, 0), validCors(), validSecurity()),
                "cache-ttl-seconds");
    }

    @Test
    void prodRejectsEmptyWildcardHttpOrPathBearingCorsOrigins() {
        assertRejected(props(validGraphql(), new GatewayProperties.CorsConfig(List.of()), validSecurity()),
                "at least one exact https origin");
        assertRejected(props(validGraphql(), new GatewayProperties.CorsConfig(List.of("https://*.example.com")),
                validSecurity()), "wildcards are forbidden");
        assertRejected(props(validGraphql(), new GatewayProperties.CorsConfig(List.of("http://portfolio.example.com")),
                validSecurity()), "exact https origins");
        assertRejected(props(validGraphql(), new GatewayProperties.CorsConfig(List.of("https://portfolio.example.com/app")),
                validSecurity()), "without path");
        assertRejected(props(validGraphql(), null, validSecurity()), "at least one exact https origin");
    }

    @Test
    void prodRejectsNonHttpsOrCredentialedJwksUri() {
        assertRejected(props(validGraphql(), validCors(),
                security("http://auth.example.com/jwks", "https://issuer.example.com", validSecurity().rateLimit())),
                "jwks-uri");
        assertRejected(props(validGraphql(), validCors(),
                security("https://user:pass@auth.example.com/jwks", "https://issuer.example.com", validSecurity().rateLimit())),
                "jwks-uri");
        assertRejected(props(validGraphql(), validCors(), null), "jwks-uri");
    }

    @Test
    void prodRejectsLoopbackJwksUri() {
        assertRejected(props(validGraphql(), validCors(),
                security("https://localhost/jwks", "https://issuer.example.com", validSecurity().rateLimit())),
                "loopback");
        assertRejected(props(validGraphql(), validCors(),
                security("https://127.0.0.1/jwks", "https://issuer.example.com", validSecurity().rateLimit())),
                "loopback");
        assertRejected(props(validGraphql(), validCors(),
                security("https://[::1]/jwks", "https://issuer.example.com", validSecurity().rateLimit())),
                "loopback");
    }

    @Test
    void prodRejectsMissingNonHttpsOrLoopbackJwtIssuer() {
        assertRejected(props(validGraphql(), validCors(),
                security(validSecurity().jwksUri(), null, validSecurity().rateLimit())),
                "app.security.jwt.issuer");
        assertRejected(props(validGraphql(), validCors(),
                security(validSecurity().jwksUri(), "  ", validSecurity().rateLimit())),
                "app.security.jwt.issuer");
        assertRejected(props(validGraphql(), validCors(),
                security(validSecurity().jwksUri(), "http://issuer.example.com", validSecurity().rateLimit())),
                "app.security.jwt.issuer");
        assertRejected(props(validGraphql(), validCors(),
                security(validSecurity().jwksUri(), "https://localhost", validSecurity().rateLimit())),
                "loopback");
        assertRejected(props(validGraphql(), validCors(),
                security(validSecurity().jwksUri(), "https://user:pass@issuer.example.com", validSecurity().rateLimit())),
                "app.security.jwt.issuer");
    }

    @Test
    void prodRejectsMissingJwtAudience() {
        for (String audience : new String[] { null, "", "   " }) {
            GatewayProperties invalid = props(validGraphql(), validCors(),
                    new GatewayProperties.SecurityConfig(
                            validSecurity().jwksUri(),
                            new GatewayProperties.SecurityConfig.JwtConfig("https://issuer.example.com", audience),
                            validSecurity().rateLimit()));
            assertRejected(invalid, "app.security.jwt.audience");
        }
    }

    @Test
    void prodRejectsMissingLoopbackOrUnsecuredRedis() {
        MockEnvironment missingHost = new MockEnvironment();
        missingHost.setActiveProfiles("prod");
        missingHost.setProperty("spring.data.redis.password", "StrongProdRedisPass!2026");
        assertThatThrownBy(() -> new ProductionSecurityValidator(missingHost, validProperties())
                .validateIfProduction())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spring.data.redis.host");

        MockEnvironment loopbackHost = new MockEnvironment();
        loopbackHost.setActiveProfiles("prod");
        loopbackHost.setProperty("spring.data.redis.host", "localhost");
        loopbackHost.setProperty("spring.data.redis.password", "StrongProdRedisPass!2026");
        assertThatThrownBy(() -> new ProductionSecurityValidator(loopbackHost, validProperties())
                .validateIfProduction())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spring.data.redis.host");

        MockEnvironment missingPassword = new MockEnvironment();
        missingPassword.setActiveProfiles("prod");
        missingPassword.setProperty("spring.data.redis.host", "redis.internal.example");
        assertThatThrownBy(() -> new ProductionSecurityValidator(missingPassword, validProperties())
                .validateIfProduction())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spring.data.redis.password");
    }

    @Test
    void prodRejectsMissingOrLocalhostUpstreamRoutes() {
        assertRejected(props(null, validGraphql(), validCors(), validSecurity()), "app.gateway");
        assertRejected(props(
                new GatewayProperties.GatewayRouteConfig(null, "https://portfolio.internal.example",
                        "https://blog.internal.example", "https://media.internal.example",
                        "https://contact.internal.example", "https://analytics.internal.example"),
                validGraphql(), validCors(), validSecurity()), "app.gateway.auth");
        assertRejected(props(
                new GatewayProperties.GatewayRouteConfig("https://auth.internal.example",
                        "http://localhost:8082", "https://blog.internal.example",
                        "https://media.internal.example", "https://contact.internal.example",
                        "https://analytics.internal.example"),
                validGraphql(), validCors(), validSecurity()), "app.gateway.portfolio");
        assertRejected(props(
                new GatewayProperties.GatewayRouteConfig("http://127.0.0.1:8081",
                        "https://portfolio.internal.example", "https://blog.internal.example",
                        "https://media.internal.example", "https://contact.internal.example",
                        "https://analytics.internal.example"),
                validGraphql(), validCors(), validSecurity()), "loopback");
        assertRejected(props(
                new GatewayProperties.GatewayRouteConfig("https://auth.internal.example",
                        "https://portfolio.internal.example", "http://[::1]:8083",
                        "https://media.internal.example", "https://contact.internal.example",
                        "https://analytics.internal.example"),
                validGraphql(), validCors(), validSecurity()), "loopback");
        assertRejected(props(
                new GatewayProperties.GatewayRouteConfig("https://auth.internal.example",
                        "https://portfolio.internal.example", "https://blog.internal.example",
                        "http://0.0.0.0:8084", "https://contact.internal.example",
                        "https://analytics.internal.example"),
                validGraphql(), validCors(), validSecurity()), "loopback");
        assertRejected(props(
                new GatewayProperties.GatewayRouteConfig("https://auth.internal.example",
                        "https://portfolio.internal.example", "https://blog.internal.example",
                        "https://media.internal.example", "ftp://contact.internal.example",
                        "https://analytics.internal.example"),
                validGraphql(), validCors(), validSecurity()), "http(s)");
        assertRejected(props(
                new GatewayProperties.GatewayRouteConfig("https://auth.internal.example",
                        "https://portfolio.internal.example", "https://blog.internal.example",
                        "https://media.internal.example", "https://user:pass@contact.internal.example",
                        "https://analytics.internal.example"),
                validGraphql(), validCors(), validSecurity()), "credentials");
    }

    @Test
    void prodRejectsZeroOrNegativeRateLimits() {
        assertRejected(props(validGraphql(), validCors(),
                security(validSecurity().jwksUri(), validSecurity().jwt().issuer(),
                        new GatewayProperties.SecurityConfig.RateLimitConfig(20, 10, 30, 0, false, List.of()))),
                "strictly positive");
        assertRejected(props(validGraphql(), validCors(),
                security(validSecurity().jwksUri(), validSecurity().jwt().issuer(), null)),
                "rate-limit");
    }
}
