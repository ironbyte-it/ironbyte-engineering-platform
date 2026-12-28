package com.engineeringportfolio.gateway.filter;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Ajoute les headers de sécurité HTTP sur chaque réponse de l'API Gateway.
 *
 * <p>Ces headers durcissent la surface d'attaque contre le clickjacking, le MIME sniffing,
 * les attaques XSS via CSP, et forcent HTTPS en production (HSTS sur les requêtes HTTPS).
 *
 * <p>Ce filtre s'applique avec {@code @Order(-950)} : suffisamment tôt pour que les
 * réponses d'erreur produites par les filtres suivants (rate limiting, JWT, Spring Security)
 * portent également ces en-têtes, mais après {@link CorrelationIdFilter}.
 */
@Component
@Order(SecurityHeadersFilter.ORDER)
public class SecurityHeadersFilter implements WebFilter, Ordered {

    public static final int ORDER = -950;

    private static final String HSTS_VALUE = "max-age=31536000; includeSubDomains";

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        HttpHeaders headers = exchange.getResponse().getHeaders();
        headers.set("X-Frame-Options", "DENY");
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Referrer-Policy", "no-referrer");
        headers.set("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
        headers.set(
                "Content-Security-Policy",
                "default-src 'self'; " +
                "script-src 'self'; " +
                "style-src 'self' 'unsafe-inline'; " +
                "img-src 'self' data:; " +
                "connect-src 'self'; " +
                "base-uri 'self'; " +
                "form-action 'self';"
        );
        if ("https".equalsIgnoreCase(exchange.getRequest().getURI().getScheme())) {
            headers.set("Strict-Transport-Security", HSTS_VALUE);
        }
        return chain.filter(exchange);
    }
}
