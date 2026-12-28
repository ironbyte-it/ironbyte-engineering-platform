package com.engineeringportfolio.gateway.security.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.engineeringportfolio.gateway.config.GatewayProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client JWKS qui récupère et met en cache les clés publiques RSA de l'auth-service.
 *
 * <p>La clé publique est utilisée par le gateway pour vérifier la signature des JWT
 * sans jamais avoir accès à la clé privée (qui reste sur l'auth-service).
 *
 * <p>Le cache est invalidé après un TTL configurable afin de supporter la rotation de clés.
 * Les {@code kid} inconnus sont mis en cache négativement pendant un court TTL afin qu'un
 * attaquant ne puisse pas déclencher un appel JWKS à chaque jeton forgé (protection anti-DoS).
 */
@Component
public class JwksClient {

    private static final long DEFAULT_CACHE_TTL_SECONDS = 3600;
    private static final long UNKNOWN_KID_TTL_SECONDS = 60;
    private static final int MAX_UNKNOWN_KIDS = 1024;

    private final WebClient webClient;
    private final ObjectMapper objectMapper;

    // Cache par Key ID (kid) -> (publicKey, expiresAt)
    private final Map<String, CachedKey> keyCache = new ConcurrentHashMap<>();
    // Cache négatif des kid absents du JWKS -> expiration
    private final Map<String, Instant> unknownKids = new ConcurrentHashMap<>();

    public JwksClient(WebClient.Builder webClientBuilder, GatewayProperties properties, ObjectMapper objectMapper) {
        this.webClient = webClientBuilder.baseUrl(properties.security().jwksUri()).build();
        this.objectMapper = objectMapper;
    }

    /**
     * Retourne la clé publique associée au {@code kid}, en la récupérant depuis le JWKS
     * si elle est absente ou expirée du cache.
     */
    public Mono<PublicKey> getPublicKey(String kid) {
        CachedKey cached = keyCache.get(kid);
        if (cached != null && !cached.isExpired()) {
            return Mono.just(cached.publicKey());
        }
        Instant unknownUntil = unknownKids.get(kid);
        if (unknownUntil != null && unknownUntil.isAfter(Instant.now())) {
            return Mono.error(new IllegalStateException("Clé kid=" + kid + " introuvable dans le JWKS"));
        }
        return fetchJwksJson()
                .flatMap(json -> {
                    try {
                        Map<String, Object> jwks = objectMapper.readValue(json, Map.class);
                        List<Map<String, Object>> keys = (List<Map<String, Object>>) jwks.get("keys");
                        if (keys == null) {
                            return Mono.error(new IllegalStateException("JWKS ne contient pas de clés"));
                        }
                        return keys.stream()
                                .filter(key -> kid.equals(key.get("kid")))
                                .findFirst()
                                .map(key -> Mono.fromCallable(() -> buildRsaPublicKey(key))
                                        .map(publicKey -> {
                                            unknownKids.remove(kid);
                                            keyCache.put(kid, new CachedKey(publicKey, Instant.now().plusSeconds(DEFAULT_CACHE_TTL_SECONDS)));
                                            return publicKey;
                                        }))
                                .<Mono<PublicKey>>orElseGet(() -> {
                                    rememberUnknownKid(kid);
                                    return Mono.error(new IllegalStateException("Clé kid=" + kid + " introuvable dans le JWKS"));
                                });
                    } catch (Exception ex) {
                        return Mono.error(new IllegalStateException("Impossible de parser le JWKS", ex));
                    }
                });
    }

    private void rememberUnknownKid(String kid) {
        Instant now = Instant.now();
        if (unknownKids.size() >= MAX_UNKNOWN_KIDS) {
            unknownKids.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
            if (unknownKids.size() >= MAX_UNKNOWN_KIDS) {
                unknownKids.clear();
            }
        }
        unknownKids.put(kid, now.plusSeconds(UNKNOWN_KID_TTL_SECONDS));
    }

    private Mono<String> fetchJwksJson() {
        return webClient.get()
                .retrieve()
                .bodyToMono(String.class)
                .onErrorResume(ex -> Mono.error(new IllegalStateException("Impossible de charger le JWKS", ex)));
    }

    private RSAPublicKey buildRsaPublicKey(Map<String, Object> jwk) throws Exception {
        String kty = (String) jwk.get("kty");
        if (!"RSA".equals(kty)) {
            throw new IllegalStateException("Type de clé JWKS non supporté: " + kty);
        }
        String nB64 = (String) jwk.get("n");
        String eB64 = (String) jwk.get("e");
        if (nB64 == null || eB64 == null) {
            throw new IllegalStateException("Clé JWKS incomplète (n ou e manquant)");
        }
        BigInteger modulus = new BigInteger(1, base64UrlDecode(nB64));
        BigInteger publicExponent = new BigInteger(1, base64UrlDecode(eB64));
        RSAPublicKeySpec spec = new RSAPublicKeySpec(modulus, publicExponent);
        KeyFactory kf = KeyFactory.getInstance("RSA");
        return (RSAPublicKey) kf.generatePublic(spec);
    }

    private static byte[] base64UrlDecode(String str) {
        String base64 = str.replace('-', '+').replace('_', '/');
        switch (str.length() % 4) {
            case 2 -> base64 += "==";
            case 3 -> base64 += "=";
        }
        return Base64.getDecoder().decode(base64);
    }

    private record CachedKey(PublicKey publicKey, Instant expiresAt) {
        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }
}
