package com.engineeringportfolio.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationIdFilterTest {

    private static final String HEADER = "X-Correlation-ID";

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    private ServerWebExchange run(MockServerWebExchange exchange) {
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        WebFilterChain chain = ex -> {
            forwarded.set(ex);
            return Mono.empty();
        };
        filter.filter(exchange, chain).block();
        return forwarded.get();
    }

    @Test
    void generatesUuidWhenHeaderAbsentAndEchoesItOnRequestAndResponse() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/projects").build());

        ServerWebExchange forwarded = run(exchange);

        String attribute = (String) exchange.getAttribute(HEADER);
        assertThat(attribute).isNotBlank();
        assertThat(UUID.fromString(attribute)).isNotNull();
        assertThat(forwarded.getRequest().getHeaders().getFirst(HEADER)).isEqualTo(attribute);
        assertThat(exchange.getResponse().getHeaders().getFirst(HEADER)).isEqualTo(attribute);
    }

    @Test
    void preservesSafeClientSuppliedCorrelationId() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/graphql").header(HEADER, "req-2026.12_ABC").build());

        ServerWebExchange forwarded = run(exchange);

        assertThat(forwarded.getRequest().getHeaders().getFirst(HEADER)).isEqualTo("req-2026.12_ABC");
        assertThat(exchange.getResponse().getHeaders().getFirst(HEADER)).isEqualTo("req-2026.12_ABC");
    }

    @Test
    void replacesUnsafeCorrelationIdValuesToPreventLogAndHeaderInjection() {
        List<String> unsafeValues = List.of(
                "bad value with spaces",
                "<script>alert(1)</script>",
                "a".repeat(65),
                "trace;drop table",
                "id/with/slash"
        );
        for (String unsafe : unsafeValues) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.get("/graphql").header(HEADER, unsafe).build());

            ServerWebExchange forwarded = run(exchange);

            String applied = forwarded.getRequest().getHeaders().getFirst(HEADER);
            assertThat(applied).as("unsafe value %s", unsafe)
                    .isNotEqualTo(unsafe)
                    .matches("^[0-9a-f-]{36}$");
            assertThat(exchange.getResponse().getHeaders().getFirst(HEADER)).isEqualTo(applied);
        }
    }

    @Test
    void collapsesMultipleIncomingHeaderValuesToSingleSanitizedValue() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/health/live").header(HEADER, "first", "second").build());

        ServerWebExchange forwarded = run(exchange);

        assertThat(forwarded.getRequest().getHeaders().get(HEADER)).containsExactly("first");
        assertThat(exchange.getResponse().getHeaders().get(HEADER)).containsExactly("first");
    }
}
