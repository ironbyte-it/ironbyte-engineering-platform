package com.engineeringportfolio.gateway.security.filter;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TokenRevocationCheckFilterTest {

    private StringRedisTemplate redisTemplate;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
    }

    private static GatewayProperties properties() {
        return new GatewayProperties(null, null, null, null);
    }

    private static MockServerWebExchange exchangeWithClaims(Object claims) {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/projects").build());
        if (claims != null) {
            exchange.getAttributes().put("jwt.claims", claims);
        }
        return exchange;
    }

    private static WebFilterChain recordingChain(AtomicBoolean called) {
        return ex -> {
            called.set(true);
            return Mono.empty();
        };
    }

    @Test
    void requestWithoutValidatedClaimsPassesWithoutTouchingRedis() {
        TokenRevocationCheckFilter filter = new TokenRevocationCheckFilter(
                redisTemplate, new MockEnvironment().withProperty("app.redis.allow-local-fallback", "true"), properties());
        MockServerWebExchange exchange = exchangeWithClaims(null);
        AtomicBoolean called = new AtomicBoolean();

        filter.filter(exchange, recordingChain(called)).block();

        assertThat(called).isTrue();
        verifyNoInteractions(redisTemplate);
    }

    @Test
    void nonRevokedTokenPassesAndQueriesRedisByJti() {
        when(redisTemplate.hasKey("auth:revoked:jti:jti-123")).thenReturn(false);
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("test");
        TokenRevocationCheckFilter filter = new TokenRevocationCheckFilter(redisTemplate, environment, properties());
        MockServerWebExchange exchange = exchangeWithClaims(Map.of("jti", "jti-123"));
        AtomicBoolean called = new AtomicBoolean();

        filter.filter(exchange, recordingChain(called)).block();

        assertThat(called).isTrue();
        assertThat(exchange.getResponse().getStatusCode()).isNull();
        verify(redisTemplate).hasKey("auth:revoked:jti:jti-123");
    }

    @Test
    void revokedTokenIsRejectedWith401() {
        when(redisTemplate.hasKey("auth:revoked:jti:jti-revoked")).thenReturn(true);
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("test");
        TokenRevocationCheckFilter filter = new TokenRevocationCheckFilter(redisTemplate, environment, properties());
        MockServerWebExchange exchange = exchangeWithClaims(Map.of("jti", "jti-revoked"));
        AtomicBoolean called = new AtomicBoolean();

        filter.filter(exchange, recordingChain(called)).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange.getResponse().getBodyAsString().block())
                .contains("TOKEN_REVOKED")
                .doesNotContain("Exception");
    }

    @Test
    void blankJtiPassesThrough() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");
        TokenRevocationCheckFilter filter = new TokenRevocationCheckFilter(redisTemplate, environment, properties());
        MockServerWebExchange exchange = exchangeWithClaims(Map.of("jti", "  "));
        AtomicBoolean called = new AtomicBoolean();

        filter.filter(exchange, recordingChain(called)).block();

        assertThat(called).isTrue();
        verifyNoInteractions(redisTemplate);
    }

    @Test
    void redisFailureFallsBackInTestProfile() {
        when(redisTemplate.hasKey("auth:revoked:jti:jti-1"))
                .thenThrow(new RuntimeException("redis connection refused"));
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("test");
        TokenRevocationCheckFilter filter = new TokenRevocationCheckFilter(redisTemplate, environment, properties());
        MockServerWebExchange exchange = exchangeWithClaims(Map.of("jti", "jti-1"));
        AtomicBoolean called = new AtomicBoolean();

        filter.filter(exchange, recordingChain(called)).block();

        assertThat(called).isTrue();
    }

    @Test
    void redisFailureIsFailClosedWithoutLocalFallback() {
        when(redisTemplate.hasKey("auth:revoked:jti:jti-1"))
                .thenThrow(new RuntimeException("redis connection refused"));
        TokenRevocationCheckFilter filter = new TokenRevocationCheckFilter(
                redisTemplate, new MockEnvironment(), properties());
        MockServerWebExchange exchange = exchangeWithClaims(Map.of("jti", "jti-1"));
        AtomicBoolean called = new AtomicBoolean();

        filter.filter(exchange, recordingChain(called)).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("REVOCATION_STORE_UNAVAILABLE");
    }

    @Test
    void prodProfileIsAlwaysFailClosedEvenWhenLocalFallbackPropertyIsTrue() {
        when(redisTemplate.hasKey("auth:revoked:jti:jti-1"))
                .thenThrow(new RuntimeException("redis connection refused"));
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.redis.allow-local-fallback", "true");
        environment.setActiveProfiles("prod");
        TokenRevocationCheckFilter filter = new TokenRevocationCheckFilter(redisTemplate, environment, properties());
        MockServerWebExchange exchange = exchangeWithClaims(Map.of("jti", "jti-1"));
        AtomicBoolean called = new AtomicBoolean();

        filter.filter(exchange, recordingChain(called)).block();

        assertThat(called).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void downstreamErrorsFromChainArePropagatedAndNotTurnedIntoRevocationFailures() {
        when(redisTemplate.hasKey("auth:revoked:jti:jti-1")).thenReturn(false);
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");
        TokenRevocationCheckFilter filter = new TokenRevocationCheckFilter(redisTemplate, environment, properties());
        MockServerWebExchange exchange = exchangeWithClaims(Map.of("jti", "jti-1"));
        WebFilterChain failingChain = ex -> Mono.error(new IllegalStateException("downstream boom"));

        assertThatThrownBy(() -> filter.filter(exchange, failingChain).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("downstream boom");

        assertThat(exchange.getResponse().getStatusCode()).isNull();
    }
}
