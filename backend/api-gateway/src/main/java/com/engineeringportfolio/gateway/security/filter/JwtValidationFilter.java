package com.engineeringportfolio.gateway.security.filter;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import com.engineeringportfolio.gateway.security.client.JwksClient;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Filtre de validation JWT RS256 via JWKS.
 *
 * <p>Pour chaque requête portant un header {@code Authorization: Bearer <token>} :
 * <ul>
 *   <li>Extrait le {@code kid} de l'en-tête JWT (sans validation de signature)</li>
 *   <li>Récupère la clé publique correspondante depuis le JWKS de l'auth-service</li>
 *   <li>Vérifie la signature RS256 (rejette {@code alg: none})</li>
 *   <li>Vérifie les claims requis : {@code jti}, {@code sub}, {@code exp}, {@code iat}, {@code iss}</li>
 *   <li>En cas d'échec, rejette avec 401 et un code d'erreur RFC 7807</li>
 * </ul>
 *
 * <p>La révocation du token (JTI) est vérifiée séparément par {@link TokenRevocationCheckFilter}.
 *
 * <p>Ce filtre s'applique avec {@code @Order(-700)} : après le rate limiting (-800) et
 * avant la chaîne Spring Security (-100 par défaut), afin que les rejets 401/503 produits
 * ici ne soient pas court-circuités par Spring Security.
 */
@Component
@Order(JwtValidationFilter.ORDER)
public class JwtValidationFilter implements WebFilter, Ordered {

    public static final int ORDER = -700;

    private static final Logger log = LoggerFactory.getLogger(JwtValidationFilter.class);

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String REQUIRED_ALGORITHM = "RS256";

    private static final Set<String> REQUIRED_CLAIMS = Set.of("jti", "sub", "exp", "iat", "iss", "aud");

    /**
     * Routes publiques intentionnellement accessibles sans jeton.
     *
     * <p>La correspondance est strictement exacte (pas de {@code startsWith}) afin qu'un
     * chemin comme {@code /api/v1/auth/loginAnything} ou {@code /health/live/extra} ne
     * contourne pas la validation JWT. Les sous-routes publiques (probes Actuator,
     * alias de santé) sont listées explicitement.
     */
    private static final Set<String> PUBLIC_EXACT_PATHS = Set.of(
            "/api/v1/auth/login",
            "/api/v1/auth/register",
            "/api/v1/auth/refresh",
            "/api/v1/auth/logout",
            "/api/v1/auth/.well-known/jwks.json",
            "/actuator/health",
            "/actuator/health/liveness",
            "/actuator/health/readiness",
            "/health/live",
            "/health/ready"
    );

    private final JwksClient jwksClient;
    private final ObjectMapper objectMapper;
    private final String issuer;
    private final String audience;

    public JwtValidationFilter(JwksClient jwksClient,
                               ObjectMapper objectMapper,
                               GatewayProperties properties) {
        this.jwksClient = jwksClient;
        this.objectMapper = objectMapper;
        GatewayProperties.SecurityConfig.JwtConfig jwt = properties != null
                && properties.security() != null
                ? properties.security().jwt()
                : null;
        String configuredIssuer = jwt != null ? jwt.issuer() : null;
        if (configuredIssuer == null || configuredIssuer.isBlank()) {
            throw new IllegalStateException("app.security.jwt.issuer is required");
        }
        this.issuer = configuredIssuer.trim();
        String configuredAudience = jwt.audience();
        if (configuredAudience == null || configuredAudience.isBlank()) {
            // Backwards compatibility for callers/tests without audience; prod validation
            // (ProductionSecurityValidator) rejects a blank audience at startup.
            configuredAudience = this.issuer;
        }
        this.audience = configuredAudience.trim();
    }

    private static boolean isPublicPath(String path) {
        return PUBLIC_EXACT_PATHS.contains(path);
    }

    /**
     * Chemins accessibles anonymement mais dont le jeton, s'il est fourni, doit être
     * valide (ex. {@code /graphql} : requêtes publiques sans jeton, requêtes admin avec
     * jeton). Un jeton invalide est rejeté en 401 avant d'atteindre GraphQL.
     */
    private static boolean allowsAnonymousWithoutToken(String path) {
        return "/graphql".equals(path);
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value();

        // Les preflight CORS (OPTIONS) ne portent jamais de jeton : ils doivent atteindre
        // le filtre CORS de Spring Security (-100) qui valide l'origine et répond 200/403.
        if (HttpMethod.OPTIONS.equals(exchange.getRequest().getMethod())) {
            return chain.filter(exchange);
        }

        // Ne pas valider les routes d'authentification ni les endpoints publics (match exact)
        if (isPublicPath(path)) {
            return chain.filter(exchange);
        }

        String authHeader = exchange.getRequest().getHeaders().getFirst(AUTHORIZATION_HEADER);
        if (authHeader == null && allowsAnonymousWithoutToken(path)) {
            // Requête GraphQL publique (sans jeton) : accès anonyme autorisé.
            return chain.filter(exchange);
        }
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
            return reject(exchange, "MISSING_TOKEN", "Authorization header with Bearer token is required", HttpStatus.UNAUTHORIZED);
        }

        String token = authHeader.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            return reject(exchange, "MISSING_TOKEN", "Authorization header with Bearer token is required", HttpStatus.UNAUTHORIZED);
        }

        // Extraire le kid de l'en-tête JWT (premier segment base64url) sans valider la signature
        String kid = extractKidFromToken(token);
        if (kid == null) {
            return reject(exchange, "INVALID_TOKEN", "Unable to determine JWT key id (kid)", HttpStatus.UNAUTHORIZED);
        }

        // Seules les erreurs de récupération JWKS sont converties en 503 : les erreurs
        // émises en aval (résolveur GraphQL, routeur) ne doivent pas être masquées ici.
        return jwksClient.getPublicKey(kid)
                .switchIfEmpty(Mono.error(() -> new JwksUnavailableException(
                        new IllegalStateException("JWKS lookup returned no key"))))
                .onErrorMap(ex -> !(ex instanceof JwksUnavailableException), JwksUnavailableException::new)
                .flatMap(publicKey -> validateToken(token, publicKey))
                .flatMap(claims -> {
                    // Stocke les claims dans les attributs de l'échange pour les filtres suivants
                    exchange.getAttributes().put("jwt.claims", claims);
                    exchange.getAttributes().put("jwt.userId", claims.getSubject());
                    exchange.getAttributes().put("jwt.role", claims.get("role", String.class));
                    return chain.filter(exchange);
                })
                .onErrorResume(ExpiredJwtException.class, ex ->
                        reject(exchange, "TOKEN_EXPIRED", "Token expiré", HttpStatus.UNAUTHORIZED))
                .onErrorResume(JwtException.class, ex ->
                        reject(exchange, "INVALID_TOKEN", "Token invalide", HttpStatus.UNAUTHORIZED))
                .onErrorResume(JwksUnavailableException.class, ex ->
                        reject(exchange, "JWKS_UNAVAILABLE", "Service de validation de token indisponible", HttpStatus.SERVICE_UNAVAILABLE));
    }

    /**
     * Extrait le {@code kid} du header JWT (premier segment base64url) sans valider la signature.
     */
    private String extractKidFromToken(String token) {
        int firstDot = token.indexOf('.');
        if (firstDot < 0) {
            return null;
        }
        String headerB64 = token.substring(0, firstDot);
        try {
            byte[] headerBytes = base64UrlDecode(headerB64);
            Map<String, Object> header = objectMapper.readValue(headerBytes, Map.class);
            Object kid = header.get("kid");
            return kid != null ? kid.toString() : null;
        } catch (Exception ex) {
            log.debug("Impossible de décoder le header JWT pour extraire le kid", ex);
            return null;
        }
    }

    private Mono<Claims> validateToken(String token, PublicKey publicKey) {
        return Mono.fromCallable(() -> {
            io.jsonwebtoken.Jws<Claims> jws = Jwts.parser()
                    .verifyWith(publicKey)
                    .requireIssuer(issuer)
                    .requireAudience(audience)
                    .build()
                    .parseSignedClaims(token);

            Claims claims = jws.getPayload();

            // Vérifie l'algorithme RS256
            String alg = jws.getHeader().getAlgorithm();
            if (!REQUIRED_ALGORITHM.equals(alg)) {
                throw new JwtException("Unsupported JWT algorithm: " + alg);
            }

            // Vérifie les claims requis
            for (String claim : REQUIRED_CLAIMS) {
                if (claims.get(claim) == null) {
                    throw new JwtException("Missing required claim: " + claim);
                }
            }

            // Vérifie l'expiration
            Instant now = Instant.now();
            java.util.Date expiration = claims.getExpiration();
            if (expiration != null && expiration.toInstant().isBefore(now)) {
                throw new ExpiredJwtException(jws.getHeader(), claims, "Token expired");
            }

            return claims;
        });
    }

    private static byte[] base64UrlDecode(String str) {
        String base64 = str.replace('-', '+').replace('_', '/');
        switch (str.length() % 4) {
            case 2 -> base64 += "==";
            case 3 -> base64 += "=";
        }
        return Base64.getDecoder().decode(base64);
    }

    private Mono<Void> reject(ServerWebExchange exchange, String code, String message, HttpStatus status) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("timestamp", Instant.now().toString());
        payload.put("status", status.value());
        payload.put("error", status.getReasonPhrase());
        payload.put("code", code);
        payload.put("message", message);
        payload.put("path", exchange.getRequest().getURI().toString());
        byte[] bytes;
        try {
            // Serialize with Jackson so quotes/backslashes in the request URI cannot corrupt JSON.
            bytes = objectMapper.writeValueAsBytes(payload);
        } catch (JsonProcessingException ex) {
            bytes = ("{\"status\":" + status.value() + ",\"code\":\"" + code + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
        }
        return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(bytes)));
    }

    /** Erreur interne signalant que la clé publique n'a pas pu être obtenue depuis le JWKS. */
    private static final class JwksUnavailableException extends RuntimeException {
        JwksUnavailableException(Throwable cause) {
            super("JWKS unavailable", cause);
        }
    }
}
