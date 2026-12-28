package com.engineeringportfolio.gateway.filter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Génère ou propage l'identifiant de corrélation {@code X-Correlation-ID} sur chaque
 * requête entrante, et le réinjecte vers les services aval ainsi que dans la réponse.
 *
 * <p>Si le client fournit déjà un {@code X-Correlation-ID} sûr (max 64 caractères,
 * {@code [A-Za-z0-9._-]}), il est conservé pour permettre le traçage bout à bout.
 * Sinon (absent, trop long ou contenant des caractères de contrôle), un UUID est généré
 * afin d'empêcher toute injection dans les logs ou les en-têtes aval.
 *
 * <p>Ce filtre s'applique avec {@code @Order(-1000)} pour s'exécuter en premier,
 * avant les autres filtres du gateway et la chaîne Spring Security (ordre -100 par défaut).
 */
@Component
@Order(CorrelationIdFilter.ORDER)
public class CorrelationIdFilter implements WebFilter, Ordered {

    public static final int ORDER = -1000;

    public static final String CORRELATION_ID_HEADER = "X-Correlation-ID";

    private static final Logger log = LoggerFactory.getLogger(CorrelationIdFilter.class);

    private static final Pattern SAFE_CORRELATION_ID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String candidate = request.getHeaders().getFirst(CORRELATION_ID_HEADER);

        final String correlationId;
        if (candidate != null && SAFE_CORRELATION_ID.matcher(candidate).matches()) {
            correlationId = candidate;
        } else {
            if (candidate != null && !candidate.isBlank()) {
                log.debug("Ignoring unsafe X-Correlation-ID header supplied by client");
            }
            correlationId = UUID.randomUUID().toString();
        }

        // Stocke dans les attributs de l'échange pour que d'autres filtres puissent le lire
        exchange.getAttributes().put(CORRELATION_ID_HEADER, correlationId);

        // Réponse : permet au client de tracer sa requête (exposé via CORS)
        exchange.getResponse().getHeaders().set(CORRELATION_ID_HEADER, correlationId);

        ServerHttpRequest mutatedRequest = request.mutate()
                .headers(headers -> headers.set(CORRELATION_ID_HEADER, correlationId))
                .build();

        return chain.filter(exchange.mutate().request(mutatedRequest).build())
                .doOnSuccess(v -> log.debug("Request processed with correlationId={}", correlationId))
                .doOnError(ex -> log.warn("Request failed with correlationId={}", correlationId, ex));
    }
}
