package com.engineeringportfolio.gateway.security.filter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Vérifie que le JTI (JWT ID) du token n'est pas révoqué dans Redis.
 *
 * <p>En production, si Redis est indisponible, le filtre échoue en mode fermé (fail-closed)
 * pour garantir qu'un token révoqué ne puisse pas être utilisé.
 *
 * <p>L'accès Redis (bloquant) est exécuté sur {@code boundedElastic} afin de ne jamais
 * bloquer la boucle d'événements Netty. Seules les erreurs Redis sont converties en
 * décision de sécurité : les erreurs du reste de la chaîne (routeur, handler) sont
 * propagées telles quelles.
 *
 * <p>Ce filtre s'applique avec {@code @Order(-600)} après la validation JWT (-700)
 * et avant la chaîne Spring Security (-100 par défaut).
 */
@Component
@Order(TokenRevocationCheckFilter.ORDER)
public class TokenRevocationCheckFilter implements WebFilter, Ordered {

    public static final int ORDER = -600;

    private static final Logger log = LoggerFactory.getLogger(TokenRevocationCheckFilter.class);

    private static final String REVOKED_KEY_PREFIX = "auth:revoked:jti:";

    private final StringRedisTemplate redisTemplate;
    private final boolean allowLocalFallback;
    private final boolean prodProfile;

    public TokenRevocationCheckFilter(StringRedisTemplate redisTemplate,
                                      Environment environment,
                                      com.engineeringportfolio.gateway.config.GatewayProperties properties) {
        this.redisTemplate = redisTemplate;
        boolean profileAllowsFallback = environment.acceptsProfiles(Profiles.of("local", "test"));
        boolean propAllowsFallback = Boolean.parseBoolean(
                environment.getProperty("app.redis.allow-local-fallback", "false"));
        this.allowLocalFallback = profileAllowsFallback || propAllowsFallback;
        this.prodProfile = environment.acceptsProfiles(Profiles.of("prod"));
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        Object claims = exchange.getAttributes().get("jwt.claims");
        if (claims == null) {
            // Aucun JWT validé (ex: route publique) -> on passe
            return chain.filter(exchange);
        }

        // Extraction du jti depuis les claims (Map ou io.jsonwebtoken.Claims)
        String jti;
        if (claims instanceof io.jsonwebtoken.Claims c) {
            jti = c.getId();
        } else if (claims instanceof java.util.Map<?, ?> m) {
            Object value = m.get("jti");
            jti = value != null ? String.valueOf(value) : null;
        } else {
            return chain.filter(exchange);
        }

        if (jti == null || jti.isBlank()) {
            return chain.filter(exchange);
        }

        String key = REVOKED_KEY_PREFIX + jti;

        Mono<RevocationDecision> decision = Mono.fromCallable(() -> Boolean.TRUE.equals(redisTemplate.hasKey(key)))
                .subscribeOn(Schedulers.boundedElastic())
                .map(revoked -> revoked ? RevocationDecision.REVOKED : RevocationDecision.ALLOWED)
                .onErrorResume(ex -> {
                    if (prodProfile || !allowLocalFallback) {
                        log.error("Revocation store unavailable key={} (fail-closed)", key, ex);
                        return Mono.just(RevocationDecision.UNAVAILABLE);
                    }
                    log.warn("Revocation store unavailable key={}, allowing request (dev/test only): {}",
                            key, ex.getMessage());
                    return Mono.just(RevocationDecision.ALLOWED);
                });

        return decision.flatMap(result -> switch (result) {
            case REVOKED -> reject(exchange, "TOKEN_REVOKED", "Token révoqué", HttpStatus.UNAUTHORIZED);
            case UNAVAILABLE -> reject(exchange, "REVOCATION_STORE_UNAVAILABLE",
                    "Token revocation store unavailable", HttpStatus.SERVICE_UNAVAILABLE);
            case ALLOWED -> chain.filter(exchange);
        });
    }

    private Mono<Void> reject(ServerWebExchange exchange, String code, String message, HttpStatus status) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = """
                {
                  "timestamp": "%s",
                  "status": %d,
                  "error": "%s",
                  "code": "%s",
                  "message": "%s",
                  "path": "%s"
                }
                """.formatted(Instant.now(), status.value(), status.getReasonPhrase(), code, message,
                exchange.getRequest().getURI().getRawPath());
        return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory()
                .wrap(body.getBytes(StandardCharsets.UTF_8))));
    }

    private enum RevocationDecision {
        ALLOWED, REVOKED, UNAVAILABLE
    }
}
