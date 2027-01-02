package com.engineeringportfolio.gateway.bff.cache;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import graphql.ExecutionResult;
import graphql.language.Document;
import graphql.language.OperationDefinition;
import graphql.parser.InvalidSyntaxException;
import graphql.parser.Parser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.support.DefaultExecutionGraphQlResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cache Redis des réponses GraphQL publiques (optimisation, jamais un contrôle de sécurité).
 *
 * <p>Politique :
 * <ul>
 *   <li>seules les opérations de type {@code query} sont éligibles (jamais les mutations
 *       ni les abonnements) ;</li>
 *   <li>toute requête portant un en-tête {@code Authorization} est exclue : aucune donnée
 *       authentifiée ou personnalisée n'entre dans le cache public ;</li>
 *   <li>seules les réponses sans erreur sont mises en cache ;</li>
 *   <li>la clé est {@code gql:cache:public:<sha256(document + operation + variables)>} ;
 *       la locale étant un argument GraphQL, elle fait partie de la clé ;</li>
 *   <li>TTL : {@code app.graphql.cache-ttl-seconds} (défaut 60 s) ;</li>
 *   <li>Redis indisponible → fail-open : la requête est exécutée normalement et la
 *       réponse n'est simplement pas mise en cache.</li>
 * </ul>
 */
@Component
@Order(10)
public class GraphQlQueryCacheInterceptor implements WebGraphQlInterceptor {

    public static final String KEY_PREFIX = "gql:cache:public:";

    private static final Logger log = LoggerFactory.getLogger(GraphQlQueryCacheInterceptor.class);
    private static final int DEFAULT_TTL_SECONDS = 60;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final ObjectMapper canonicalMapper;
    private final boolean cacheEnabled;
    private final Duration ttl;

    public GraphQlQueryCacheInterceptor(StringRedisTemplate redisTemplate,
                                        ObjectMapper objectMapper,
                                        GatewayProperties properties) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.canonicalMapper = objectMapper.copy()
                .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

        var graphql = properties != null ? properties.graphql() : null;
        this.cacheEnabled = graphql != null && graphql.cacheEnabled();
        int ttlSeconds = graphql != null && graphql.cacheTtlSeconds() > 0
                ? graphql.cacheTtlSeconds()
                : DEFAULT_TTL_SECONDS;
        this.ttl = Duration.ofSeconds(ttlSeconds);
    }

    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        if (!cacheEnabled || hasAuthorizationHeader(request)) {
            return chain.next(request);
        }

        final String cacheKey;
        try {
            if (!isQueryOperation(request)) {
                return chain.next(request);
            }
            cacheKey = buildCacheKey(request);
        } catch (InvalidSyntaxException ex) {
            // Requête syntaxiquement invalide : laisser GraphQL produire l'erreur standard (non cachée)
            return chain.next(request);
        } catch (Exception ex) {
            log.debug("Unable to build GraphQL cache key, bypassing cache: {}", ex.getMessage());
            return chain.next(request);
        }

        return readCached(cacheKey, request)
                .onErrorResume(ex -> {
                    log.warn("GraphQL cache read failed (fail-open) key={}: {}", cacheKey, ex.getMessage());
                    return Mono.empty();
                })
                .switchIfEmpty(Mono.defer(() -> executeAndStore(request, chain, cacheKey)));
    }

    private Mono<WebGraphQlResponse> executeAndStore(WebGraphQlRequest request,
                                                     Chain chain,
                                                     String cacheKey) {
        return chain.next(request).flatMap(response -> {
            if (!isCacheableResponse(response)) {
                return Mono.just(response);
            }
            return store(cacheKey, response)
                    .onErrorResume(ex -> {
                        log.warn("GraphQL cache write failed (fail-open) key={}: {}", cacheKey, ex.getMessage());
                        return Mono.empty();
                    })
                    .thenReturn(response);
        });
    }

    private Mono<WebGraphQlResponse> readCached(String cacheKey, WebGraphQlRequest request) {
        return Mono.fromCallable(() -> {
                    var valueOps = redisTemplate.opsForValue();
                    return valueOps != null ? valueOps.get(cacheKey) : null;
                })
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(json -> {
                    if (json == null || json.isBlank()) {
                        return Mono.empty();
                    }
                    try {
                        Map<String, Object> specification = objectMapper.readValue(
                                json, new TypeReference<Map<String, Object>>() {
                                });
                        ExecutionResult result = ExecutionResult.fromSpecification(specification);
                        WebGraphQlResponse cached = new WebGraphQlResponse(
                                new DefaultExecutionGraphQlResponse(request.toExecutionInput(), result));
                        return Mono.just(cached);
                    } catch (Exception ex) {
                        log.warn("Ignoring corrupted GraphQL cache entry key={}: {}", cacheKey, ex.getMessage());
                        return Mono.empty();
                    }
                });
    }

    private Mono<Void> store(String cacheKey, WebGraphQlResponse response) {
        return Mono.fromRunnable(() -> {
                    try {
                        String json = objectMapper.writeValueAsString(response.toMap());
                        var valueOps = redisTemplate.opsForValue();
                        if (valueOps != null) {
                            valueOps.set(cacheKey, json, ttl);
                        }
                    } catch (JsonProcessingException ex) {
                        throw new IllegalStateException("Unable to serialize GraphQL response", ex);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic())
                .then();
    }

    private static boolean hasAuthorizationHeader(WebGraphQlRequest request) {
        return request.getHeaders().containsHeader(HttpHeaders.AUTHORIZATION);
    }

    /**
     * Détecte une opération {@code query} unique (ou nommée via {@code operationName}).
     */
    private static boolean isQueryOperation(WebGraphQlRequest request) {
        Document document = new Parser().parseDocument(request.getDocument());
        List<OperationDefinition> operations = document.getDefinitionsOfType(OperationDefinition.class);
        OperationDefinition operation = selectOperation(operations, request.getOperationName());
        return operation != null && operation.getOperation() == OperationDefinition.Operation.QUERY;
    }

    private static OperationDefinition selectOperation(List<OperationDefinition> operations, String operationName) {
        if (operations.isEmpty()) {
            return null;
        }
        if (operationName != null && !operationName.isBlank()) {
            return operations.stream()
                    .filter(op -> op.getName() != null && op.getName().equals(operationName))
                    .findFirst()
                    .orElse(null);
        }
        return operations.size() == 1 ? operations.get(0) : null;
    }

    private String buildCacheKey(WebGraphQlRequest request) throws Exception {
        Map<String, Object> variables = request.getVariables() != null ? request.getVariables() : Map.of();
        StringBuilder canonical = new StringBuilder();
        canonical.append(request.getOperationName() == null ? "" : request.getOperationName()).append('\n');
        canonical.append(request.getDocument() == null ? "" : request.getDocument().trim()).append('\n');
        canonical.append(variables.isEmpty() ? "{}" : canonicalMapper.writeValueAsString(variables));

        byte[] digest = sha256(canonical.toString());
        return KEY_PREFIX + HexFormat.of().formatHex(digest);
    }

    private static byte[] sha256(String value) throws NoSuchAlgorithmException {
        MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");
        return messageDigest.digest(value.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isCacheableResponse(WebGraphQlResponse response) {
        return response.isValid() && response.getErrors().isEmpty();
    }
}
