package com.engineeringportfolio.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionSecurityValidatorTest {

    private static GatewayProperties props(GatewayProperties.GraphQlConfig graphql,
                                           GatewayProperties.CorsConfig cors,
                                           GatewayProperties.SecurityConfig security) {
        return new GatewayProperties(null, security, cors, graphql);
    }

    private static GatewayProperties.SecurityConfig validSecurity() {
        return new GatewayProperties.SecurityConfig(
                "https://auth-service.example.com/api/v1/auth/.well-known/jwks.json",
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
                new GatewayProperties.SecurityConfig("http://auth.example.com/jwks",
                        validSecurity().rateLimit())), "jwks-uri");
        assertRejected(props(validGraphql(), validCors(),
                new GatewayProperties.SecurityConfig("https://user:pass@auth.example.com/jwks",
                        validSecurity().rateLimit())), "jwks-uri");
        assertRejected(props(validGraphql(), validCors(), null), "jwks-uri");
    }

    @Test
    void prodRejectsZeroOrNegativeRateLimits() {
        assertRejected(props(validGraphql(), validCors(),
                new GatewayProperties.SecurityConfig(validSecurity().jwksUri(),
                        new GatewayProperties.SecurityConfig.RateLimitConfig(20, 10, 30, 0, false, List.of()))),
                "strictly positive");
        assertRejected(props(validGraphql(), validCors(),
                new GatewayProperties.SecurityConfig(validSecurity().jwksUri(), null)),
                "rate-limit");
    }
}
