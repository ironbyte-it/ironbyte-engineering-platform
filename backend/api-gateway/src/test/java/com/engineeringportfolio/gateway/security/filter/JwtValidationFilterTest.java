package com.engineeringportfolio.gateway.security.filter;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import com.engineeringportfolio.gateway.security.client.JwksClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class JwtValidationFilterTest {

    private static final String ISSUER = "https://issuer.test";
    private static final String AUDIENCE = "engineering-portfolio-api";
    private static final String KID = "kid-1";

    private static KeyPair keyPair;
    private static KeyPair otherKeyPair;

    private JwksClient jwksClient;
    private JwtValidationFilter filter;

    @BeforeAll
    static void generateKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
        otherKeyPair = generator.generateKeyPair();
    }

    private static GatewayProperties propertiesWithIssuer(String issuer) {
        return new GatewayProperties(
                null,
                new GatewayProperties.SecurityConfig(
                        "https://auth.example.test/api/v1/auth/.well-known/jwks.json",
                        new GatewayProperties.SecurityConfig.JwtConfig(issuer, AUDIENCE),
                        new GatewayProperties.SecurityConfig.RateLimitConfig(
                                20, 10, 30, 100, false, List.of("127.0.0.1", "::1"))
                ),
                null,
                null
        );
    }

    @BeforeEach
    void setUp() {
        jwksClient = mock(JwksClient.class);
        filter = new JwtValidationFilter(jwksClient, new ObjectMapper(), propertiesWithIssuer(ISSUER));
    }

    @Test
    void failsFastWhenJwtIssuerIsMissingOrBlank() {
        assertThatThrownBy(() -> new JwtValidationFilter(jwksClient, new ObjectMapper(), propertiesWithIssuer(" ")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.security.jwt.issuer");
        assertThatThrownBy(() -> new JwtValidationFilter(jwksClient, new ObjectMapper(), propertiesWithIssuer(null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.security.jwt.issuer");
    }

    private static String token(PrivateKey key, String role, Instant issuedAt, Instant expiresAt) {
        return token(key, role, issuedAt, expiresAt, AUDIENCE);
    }

    private static String token(PrivateKey key, String role, Instant issuedAt, Instant expiresAt, String audience) {
        var builder = Jwts.builder()
                .header().keyId(KID).and()
                .subject("user-42")
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .claim("role", role);
        if (audience != null) {
            builder.audience().add(audience).and();
        }
        return builder
                .signWith(key, Jwts.SIG.RS256)
                .compact();
    }

    private static String validToken(String role) {
        Instant now = Instant.now();
        return token(keyPair.getPrivate(), role, now.minus(1, ChronoUnit.MINUTES), now.plus(1, ChronoUnit.HOURS));
    }

    private static MockServerWebExchange exchange(HttpMethod method, String path, String authorizationHeader) {
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest.method(method, path);
        if (authorizationHeader != null) {
            builder.header(HttpHeaders.AUTHORIZATION, authorizationHeader);
        }
        return MockServerWebExchange.from(builder.build());
    }

    private Mono<Void> run(MockServerWebExchange exchange, AtomicBoolean chainCalled) {
        WebFilterChain chain = ex -> {
            chainCalled.set(true);
            return Mono.empty();
        };
        return filter.filter(exchange, chain);
    }

    @Test
    void graphqlWithoutAuthorizationPassesAnonymously() {
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/graphql", null);
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isTrue();
        verifyNoInteractions(jwksClient);
        assertThat(exchange.getResponse().getStatusCode()).isNull();
    }

    @Test
    void graphqlWithNonBearerAuthorizationIsRejectedWith401() {
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/graphql", "Basic dXNlcjpwYXNz");
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("MISSING_TOKEN");
    }

    @Test
    void graphqlWithBlankBearerTokenIsRejectedWith401() {
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/graphql", "Bearer    ");
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("MISSING_TOKEN");
    }

    @Test
    void graphqlWithMalformedTokenIsRejectedWith401() {
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/graphql", "Bearer not-a-jwt");
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("INVALID_TOKEN");
        verifyNoInteractions(jwksClient);
    }

    @Test
    void graphqlWithExpiredTokenIsRejectedWith401() {
        Instant past = Instant.now().minus(2, ChronoUnit.HOURS);
        String expired = token(keyPair.getPrivate(), "admin", past.minus(1, ChronoUnit.HOURS), past);
        when(jwksClient.getPublicKey(KID)).thenReturn(Mono.just(keyPair.getPublic()));
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/graphql", "Bearer " + expired);
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("TOKEN_EXPIRED");
    }

    @Test
    void tokenWithMissingAudienceIsRejectedWith401() {
        Instant now = Instant.now();
        String missingAudience = token(keyPair.getPrivate(), "admin",
                now.minus(1, ChronoUnit.MINUTES), now.plus(1, ChronoUnit.HOURS), null);
        when(jwksClient.getPublicKey(KID)).thenReturn(Mono.just(keyPair.getPublic()));
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/graphql", "Bearer " + missingAudience);
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("INVALID_TOKEN");
    }

    @Test
    void tokenWithWrongAudienceIsRejectedWith401() {
        Instant now = Instant.now();
        String wrongAudience = token(keyPair.getPrivate(), "admin",
                now.minus(1, ChronoUnit.MINUTES), now.plus(1, ChronoUnit.HOURS), "another-service");
        when(jwksClient.getPublicKey(KID)).thenReturn(Mono.just(keyPair.getPublic()));
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/graphql", "Bearer " + wrongAudience);
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("INVALID_TOKEN");
    }

    @Test
    void rejectionBodyIsValidJsonWithQuotedQueryParameters() throws Exception {
        // Build from a pre-encoded URI so MockServerHttpRequest does not double-encode the query.
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(HttpMethod.GET,
                        URI.create("/api/v1/projects?search=%22quoted%5Cvalue")).build());
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isFalse();
        String raw = exchange.getResponse().getBodyAsString().block();
        JsonNode body = new ObjectMapper().readTree(raw);
        assertThat(body.path("status").asInt()).isEqualTo(401);
        assertThat(body.path("code").asText()).isEqualTo("MISSING_TOKEN");
        assertThat(body.path("path").asText())
                .isEqualTo(exchange.getRequest().getURI().toString())
                .contains("search=%22quoted%5Cvalue");
    }

    @Test
    void graphqlWithTokenSignedByAnotherKeyIsRejectedWith401() {
        String forged = token(otherKeyPair.getPrivate(), "admin",
                Instant.now().minus(1, ChronoUnit.MINUTES), Instant.now().plus(1, ChronoUnit.HOURS));
        when(jwksClient.getPublicKey(KID)).thenReturn(Mono.just(keyPair.getPublic()));
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/graphql", "Bearer " + forged);
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("INVALID_TOKEN");
    }

    @Test
    void graphqlWithValidTokenStoresUserAttributesAndContinues() {
        String valid = validToken("admin");
        when(jwksClient.getPublicKey(KID)).thenReturn(Mono.just(keyPair.getPublic()));
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/graphql", "Bearer " + valid);
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isTrue();
        assertThat(exchange.getResponse().getStatusCode()).isNull();
        assertThat(exchange.getAttributes()).containsKey("jwt.claims");
        assertThat(exchange.getAttributes().get("jwt.userId")).isEqualTo("user-42");
        assertThat(exchange.getAttributes().get("jwt.role")).isEqualTo("admin");
    }

    @Test
    void graphqlWithUnavailableJwksReturns503() {
        String valid = validToken("admin");
        when(jwksClient.getPublicKey(KID)).thenReturn(Mono.error(new IllegalStateException("jwks down")));
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/graphql", "Bearer " + valid);
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("JWKS_UNAVAILABLE");
    }

    @Test
    void protectedRouteWithoutTokenIsStillRejected() {
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/portfolio/profile", null);
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("MISSING_TOKEN");
    }

    @Test
    void protectedRouteWithValidTokenContinues() {
        String valid = validToken("user");
        when(jwksClient.getPublicKey(KID)).thenReturn(Mono.just(keyPair.getPublic()));
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/projects", "Bearer " + valid);
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isTrue();
        assertThat(exchange.getAttributes().get("jwt.role")).isEqualTo("user");
    }

    @Test
    void publicAuthPathStillSkipsValidation() {
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/api/v1/auth/login", null);
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isTrue();
        verifyNoInteractions(jwksClient);
    }

    @Test
    void authPublicPrefixLookalikesRequireToken() {
        for (String path : List.of(
                "/api/v1/auth/loginAnything",
                "/api/v1/auth/login/extra",
                "/api/v1/auth/registerx",
                "/api/v1/auth/refresh-token",
                "/api/v1/auth/logout/extra",
                "/api/v1/auth/.well-known/jwks.json.bak")) {
            MockServerWebExchange exchange = exchange(HttpMethod.POST, path, null);
            AtomicBoolean called = new AtomicBoolean();

            run(exchange, called).block();

            assertThat(called).as(path).isFalse();
            assertThat(exchange.getResponse().getStatusCode()).as(path).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(exchange.getResponse().getBodyAsString().block()).as(path).contains("MISSING_TOKEN");
        }
        verifyNoInteractions(jwksClient);
    }

    @Test
    void corsPreflightOnProtectedRoutePassesWithoutToken() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(HttpMethod.OPTIONS, "/api/v1/projects")
                        .header(HttpHeaders.ORIGIN, "https://portfolio.example.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .build());
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isTrue();
        assertThat(exchange.getResponse().getStatusCode()).isNull();
        verifyNoInteractions(jwksClient);
    }

    @Test
    void healthProbesArePublicButOtherActuatorEndpointsRequireToken() {
        for (String path : List.of(
                "/actuator/health",
                "/actuator/health/liveness",
                "/actuator/health/readiness",
                "/health/live",
                "/health/ready")) {
            AtomicBoolean called = new AtomicBoolean();
            run(exchange(HttpMethod.GET, path, null), called).block();
            assertThat(called).as(path).isTrue();
        }

        AtomicBoolean metricsCalled = new AtomicBoolean();
        MockServerWebExchange metrics = exchange(HttpMethod.GET, "/actuator/prometheus", null);
        run(metrics, metricsCalled).block();
        assertThat(metricsCalled).isFalse();
        assertThat(metrics.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(metrics.getResponse().getBodyAsString().block()).contains("MISSING_TOKEN");
    }

    @Test
    void healthPrefixLookalikesRequireToken() {
        for (String path : List.of(
                "/actuator/health/unknown",
                "/actuator/health/liveness/extra",
                "/health/unknown",
                "/health/live/extra",
                "/health/ready/anything")) {
            MockServerWebExchange exchange = exchange(HttpMethod.GET, path, null);
            AtomicBoolean called = new AtomicBoolean();

            run(exchange, called).block();

            assertThat(called).as(path).isFalse();
            assertThat(exchange.getResponse().getStatusCode()).as(path).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
        verifyNoInteractions(jwksClient);
    }

    @Test
    void invalidSignatureErrorDoesNotLeakInternalExceptionMessage() throws Exception {
        String forged = token(otherKeyPair.getPrivate(), "admin",
                Instant.now().minus(1, ChronoUnit.MINUTES), Instant.now().plus(1, ChronoUnit.HOURS));
        when(jwksClient.getPublicKey(KID)).thenReturn(Mono.just(keyPair.getPublic()));
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/graphql", "Bearer " + forged);
        AtomicBoolean called = new AtomicBoolean();

        run(exchange, called).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        String raw = exchange.getResponse().getBodyAsString().block();
        JsonNode body = new ObjectMapper().readTree(raw);
        assertThat(body.path("code").asText()).isEqualTo("INVALID_TOKEN");
        assertThat(body.path("message").asText()).isEqualTo("Token invalide");
        assertThat(raw).doesNotContain("signature").doesNotContain("JWT").doesNotContain("Exception");
    }

    @Test
    void downstreamErrorsAreNotMaskedAsJwksUnavailable() {
        String valid = validToken("user");
        when(jwksClient.getPublicKey(KID)).thenReturn(Mono.just(keyPair.getPublic()));
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/graphql", "Bearer " + valid);
        WebFilterChain failingChain = ex -> Mono.error(new IllegalStateException("downstream boom"));

        assertThatThrownBy(() -> filter.filter(exchange, failingChain).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("downstream boom");

        assertThat(exchange.getResponse().getStatusCode()).isNull();
    }
}
