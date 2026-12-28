package com.engineeringportfolio.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityHeadersFilterTest {

    private final SecurityHeadersFilter filter = new SecurityHeadersFilter();

    @Test
    void addsHardeningHeadersOnHttpResponses() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://localhost:8080/health/live").build());
        AtomicBoolean called = new AtomicBoolean();
        WebFilterChain chain = ex -> {
            called.set(true);
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();

        assertThat(called).isTrue();
        HttpHeaders headers = exchange.getResponse().getHeaders();
        assertThat(headers.getFirst("X-Frame-Options")).isEqualTo("DENY");
        assertThat(headers.getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(headers.getFirst("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(headers.getFirst("Permissions-Policy")).contains("camera=()", "microphone=()", "geolocation=()");
        assertThat(headers.getFirst("Content-Security-Policy"))
                .contains("default-src 'self'")
                .contains("base-uri 'self'")
                .contains("form-action 'self'");
        assertThat(headers.getFirst("Strict-Transport-Security")).isNull();
    }

    @Test
    void addsHstsOnlyOnHttpsRequests() {
        MockServerWebExchange https = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://api.example.com/graphql").build());

        filter.filter(https, ex -> Mono.empty()).block();

        assertThat(https.getResponse().getHeaders().getFirst("Strict-Transport-Security"))
                .isEqualTo("max-age=31536000; includeSubDomains");
    }
}
