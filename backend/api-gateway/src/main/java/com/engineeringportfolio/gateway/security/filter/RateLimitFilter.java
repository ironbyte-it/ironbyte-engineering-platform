package com.engineeringportfolio.gateway.security.filter;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import com.engineeringportfolio.gateway.security.ClientIpResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Filtre de rate limiting par IP basé sur Redis (script Lua atomique {@code INCR + EXPIRE}).
 *
 * <p>Buckets (fenêtre fixe de 60 secondes) :
 * <ul>
 *   <li>{@code /api/v1/auth/login} -> {@code login}</li>
 *   <li>{@code /api/v1/auth/register} -> {@code register}</li>
 *   <li>{@code /api/v1/auth/refresh} -> {@code refresh}</li>
 *   <li>toute autre route -> {@code default}</li>
 * </ul>
 *
 * <p>La clé Redis est {@code auth:rl:{bucket}:{ip}} (même format que l'auth-service).
 * L'IP est résolue via {@link ClientIpResolver} : {@code X-Forwarded-For} n'est pris en
 * compte que si la requête provient d'un proxy de confiance, ce qui empêche l'usurpation
 * d'IP pour contourner la limite.
 *
 * <p>Réponses :
 * <ul>
 *   <li>limite dépassée : {@code 429 Too Many Requests}, {@code Retry-After: 60}, corps RFC 7807
 *       ({@code application/problem+json}, code {@code RATE_LIMIT_EXCEEDED}) ;</li>
 *   <li>Redis indisponible : mode fail-closed ({@code 503}, code {@code RATE_LIMIT_STORE_UNAVAILABLE})
 *       sauf en profils {@code local}/{@code test} où un compteur mémoire de secours est utilisé.</li>
 * </ul>
 *
 * <p>Ordre : {@code -800}, avant les filtres JWT ({@code -700}) et la chaîne Spring Security
 * ({@code -100} par défaut), afin de protéger les endpoints d'authentification en premier.
 */
@Component
@Order(RateLimitFilter.ORDER)
public class RateLimitFilter implements WebFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    public static final int ORDER = -800;

    private static final String KEY_PREFIX = "auth:rl:";
    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final String RETRY_AFTER_SECONDS = "60";
    private static final int MAX_LOCAL_ENTRIES = 10_000;

    private static final int DEFAULT_LOGIN_LIMIT = 20;
    private static final int DEFAULT_REGISTER_LIMIT = 10;
    private static final int DEFAULT_REFRESH_LIMIT = 30;
    private static final int DEFAULT_LIMIT = 100;

    private static final DefaultRedisScript<Long> INCR_SCRIPT = new DefaultRedisScript<>(
            "local current = redis.call('INCR', KEYS[1]); " +
            "if current == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end; " +
            "return current;",
            Long.class
    );

    private final StringRedisTemplate redisTemplate;
    private final ClientIpResolver clientIpResolver;
    private final ObjectMapper objectMapper;
    private final boolean allowLocalFallback;
    private final Map<String, LocalWindow> localStore = new ConcurrentHashMap<>();

    private final int loginLimitPerMinute;
    private final int registerLimitPerMinute;
    private final int refreshLimitPerMinute;
    private final int defaultLimitPerMinute;

    public RateLimitFilter(StringRedisTemplate redisTemplate,
                           ClientIpResolver clientIpResolver,
                           GatewayProperties properties,
                           ObjectMapper objectMapper,
                           Environment environment) {
        this.redisTemplate = redisTemplate;
        this.clientIpResolver = clientIpResolver;
        this.objectMapper = objectMapper;
        // Fallback mémoire autorisé uniquement en local/test ; fail-closed partout ailleurs (dont prod)
        this.allowLocalFallback = environment.acceptsProfiles(Profiles.of("local", "test"));

        GatewayProperties.SecurityConfig security = properties != null ? properties.security() : null;
        GatewayProperties.SecurityConfig.RateLimitConfig rateLimit = security != null ? security.rateLimit() : null;
        this.loginLimitPerMinute = rateLimit != null ? rateLimit.loginPerMinute() : DEFAULT_LOGIN_LIMIT;
        this.registerLimitPerMinute = rateLimit != null ? rateLimit.registerPerMinute() : DEFAULT_REGISTER_LIMIT;
        this.refreshLimitPerMinute = rateLimit != null ? rateLimit.refreshPerMinute() : DEFAULT_REFRESH_LIMIT;
        this.defaultLimitPerMinute = rateLimit != null ? rateLimit.defaultPerMinute() : DEFAULT_LIMIT;
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        // Les preflight CORS ne consomment pas de quota
        if (HttpMethod.OPTIONS.equals(exchange.getRequest().getMethod())) {
            return chain.filter(exchange);
        }

        String rawPath = exchange.getRequest().getPath().value();
        String path = normalizePath(rawPath);

        // Les sondes de santé ne doivent jamais être throttlées
        if (isHealthProbe(path)) {
            return chain.filter(exchange);
        }

        Bucket bucket = selectBucket(path);
        String ip = clientIpResolver.resolve(exchange.getRequest());
        String key = KEY_PREFIX + bucket.name() + ":" + ip;

        Mono<ConsumptionResult> decision = Mono.fromCallable(() -> tryConsume(key, bucket.limitPerMinute()))
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(ex -> {
                    log.error("Unexpected error while evaluating rate limit key={}", key, ex);
                    return Mono.just(ConsumptionResult.unavailable());
                });

        return decision.flatMap(result -> {
            if (result.storeUnavailable()) {
                return reject(exchange, HttpStatus.SERVICE_UNAVAILABLE,
                        "RATE_LIMIT_STORE_UNAVAILABLE",
                        "Rate limiting service is temporarily unavailable.", null);
            }
            if (!result.allowed()) {
                String detail = "Too many requests. Limit: " + bucket.limitPerMinute()
                        + " requests per minute. Please try again later.";
                return reject(exchange, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMIT_EXCEEDED",
                        detail, RETRY_AFTER_SECONDS);
            }
            return chain.filter(exchange);
        });
    }

    private String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return "/";
        }
        String lower = rawPath.toLowerCase(Locale.ROOT);
        // Collapse les slashes multiples pour éviter des contournements triviaux du bucket
        String collapsed = lower.replaceAll("/{2,}", "/");
        // Supprime un slash final éventuel (sauf racine)
        while (collapsed.length() > 1 && collapsed.endsWith("/")) {
            collapsed = collapsed.substring(0, collapsed.length() - 1);
        }
        return collapsed;
    }

    private boolean isHealthProbe(String path) {
        return path.equals("/health")
                || path.startsWith("/health/")
                || path.equals("/actuator/health")
                || path.startsWith("/actuator/health/");
    }

    private Bucket selectBucket(String path) {
        if (matchesBase(path, "/api/v1/auth/login")) {
            return new Bucket("login", loginLimitPerMinute);
        }
        if (matchesBase(path, "/api/v1/auth/register")) {
            return new Bucket("register", registerLimitPerMinute);
        }
        if (matchesBase(path, "/api/v1/auth/refresh")) {
            return new Bucket("refresh", refreshLimitPerMinute);
        }
        return new Bucket("default", defaultLimitPerMinute);
    }

    private boolean matchesBase(String path, String base) {
        return path.equals(base) || path.startsWith(base + "/");
    }

    /**
     * Incrémente le compteur (Redis en priorité, fallback mémoire uniquement en local/test).
     * Une limite {@code <= 0} désactive le rate limiting pour le bucket.
     */
    private ConsumptionResult tryConsume(String key, int limitPerMinute) {
        if (limitPerMinute <= 0) {
            return ConsumptionResult.allow();
        }

        if (redisTemplate != null) {
            try {
                Long count = redisTemplate.execute(
                        INCR_SCRIPT,
                        List.of(key),
                        String.valueOf(WINDOW.getSeconds())
                );
                if (count == null) {
                    throw new IllegalStateException("Redis rate-limit script returned no result");
                }
                return count <= limitPerMinute ? ConsumptionResult.allow() : ConsumptionResult.deny();
            } catch (Exception ex) {
                if (!allowLocalFallback) {
                    log.error("Redis unavailable while checking rate limit key={} (fail-closed)", key, ex);
                    return ConsumptionResult.unavailable();
                }
                log.warn("Redis unavailable while checking rate limit key={}, using local fallback (dev/test only): {}",
                        key, ex.getMessage());
            }
        } else if (!allowLocalFallback) {
            log.error("RedisTemplate unavailable while checking rate limit key={} (fail-closed)", key);
            return ConsumptionResult.unavailable();
        }

        long localCount = tryConsumeLocal(key);
        return localCount <= limitPerMinute ? ConsumptionResult.allow() : ConsumptionResult.deny();
    }

    private long tryConsumeLocal(String key) {
        Instant now = Instant.now();
        if (localStore.size() > MAX_LOCAL_ENTRIES) {
            localStore.entrySet().removeIf(entry -> !entry.getValue().resetAt().isAfter(now));
        }
        LocalWindow state = localStore.compute(key, (k, existing) -> {
            if (existing == null || !existing.resetAt().isAfter(now)) {
                return new LocalWindow(1, now.plus(WINDOW));
            }
            return new LocalWindow(existing.count() + 1, existing.resetAt());
        });
        return state.count();
    }

    private Mono<Void> reject(ServerWebExchange exchange,
                              HttpStatus status,
                              String code,
                              String detail,
                              String retryAfterSeconds) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (retryAfterSeconds != null) {
            exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, retryAfterSeconds);
        }

        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", "about:blank");
        problem.put("title", status.getReasonPhrase());
        problem.put("status", status.value());
        problem.put("detail", detail);
        problem.put("instance", exchange.getRequest().getURI().getRawPath());
        problem.put("code", code);
        problem.put("timestamp", Instant.now().toString());

        byte[] body;
        try {
            body = objectMapper.writeValueAsBytes(problem);
        } catch (Exception ex) {
            body = ("{\"status\":" + status.value() + ",\"code\":\"" + code + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
        }
        return exchange.getResponse().writeWith(
                Mono.just(exchange.getResponse().bufferFactory().wrap(body))
        );
    }

    private record Bucket(String name, int limitPerMinute) {}

    private record LocalWindow(long count, Instant resetAt) {}

    private record ConsumptionResult(boolean allowed, boolean storeUnavailable) {
        static ConsumptionResult allow() {
            return new ConsumptionResult(true, false);
        }

        static ConsumptionResult deny() {
            return new ConsumptionResult(false, false);
        }

        static ConsumptionResult unavailable() {
            return new ConsumptionResult(false, true);
        }
    }
}
