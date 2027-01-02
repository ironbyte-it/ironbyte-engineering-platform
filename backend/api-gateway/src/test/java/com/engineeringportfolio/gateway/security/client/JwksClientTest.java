package com.engineeringportfolio.gateway.security.client;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwksClientTest {

    private static final String JWKS_URI = "https://auth.example.test/api/v1/auth/.well-known/jwks.json";

    private static KeyPair keyPair;

    @BeforeAll
    static void generateKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
    }

    private static GatewayProperties properties() {
        return new GatewayProperties(
                null,
                new GatewayProperties.SecurityConfig(JWKS_URI, null, null),
                null,
                null
        );
    }

    private static JwksClient client(ExchangeFunction exchangeFunction) {
        return new JwksClient(WebClient.builder().exchangeFunction(exchangeFunction), properties(), new ObjectMapper());
    }

    private static String unsignedToBase64Url(BigInteger value) {
        byte[] bytes = value.toByteArray();
        if (bytes.length > 1 && bytes[0] == 0) {
            bytes = Arrays.copyOfRange(bytes, 1, bytes.length);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String jwksWithKey(String kid, KeyPair pair, String kty) {
        RSAPublicKey publicKey = (RSAPublicKey) pair.getPublic();
        return """
                {"keys":[{"kty":"%s","kid":"%s","use":"sig","alg":"RS256","n":"%s","e":"%s"}]}
                """.formatted(kty, kid,
                unsignedToBase64Url(publicKey.getModulus()),
                unsignedToBase64Url(publicKey.getPublicExponent()));
    }

    private static ClientResponse json(HttpStatus status, String body) {
        return ClientResponse.create(status)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body(body)
                .build();
    }

    @Test
    void knownKidIsFetchedOnceThenServedFromCache() {
        AtomicInteger calls = new AtomicInteger();
        JwksClient client = client(request -> {
            calls.incrementAndGet();
            return Mono.just(json(HttpStatus.OK, jwksWithKey("kid-1", keyPair, "RSA")));
        });

        PublicKey first = client.getPublicKey("kid-1").block();
        PublicKey second = client.getPublicKey("kid-1").block();

        assertThat(first).isEqualTo(keyPair.getPublic());
        assertThat(second).isEqualTo(keyPair.getPublic());
        assertThat(calls).hasValue(1);
    }

    @Test
    void unknownKidIsNegativelyCachedSoRepeatedForgedTokensDoNotHitJwks() {
        AtomicInteger calls = new AtomicInteger();
        JwksClient client = client(request -> {
            calls.incrementAndGet();
            return Mono.just(json(HttpStatus.OK, jwksWithKey("kid-1", keyPair, "RSA")));
        });

        for (int i = 0; i < 11; i++) {
            assertThatThrownBy(() -> client.getPublicKey("forged-kid").block())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("introuvable");
        }

        assertThat(calls).hasValue(1);
    }

    @Test
    void knownKidAfterUnknownLookupIsStillResolved() {
        AtomicInteger calls = new AtomicInteger();
        JwksClient client = client(request -> {
            calls.incrementAndGet();
            return Mono.just(json(HttpStatus.OK, jwksWithKey("kid-1", keyPair, "RSA")));
        });

        assertThatThrownBy(() -> client.getPublicKey("unknown").block())
                .isInstanceOf(IllegalStateException.class);
        PublicKey key = client.getPublicKey("kid-1").block();

        assertThat(key).isEqualTo(keyPair.getPublic());
        assertThat(calls).hasValue(2);
    }

    @Test
    void nonRsaKeyIsRejected() {
        JwksClient client = client(request ->
                Mono.just(json(HttpStatus.OK, jwksWithKey("kid-sym", keyPair, "oct"))));

        assertThatThrownBy(() -> client.getPublicKey("kid-sym").block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Type de clé");
    }

    @Test
    void malformedJwksIsRejected() {
        JwksClient client = client(request -> Mono.just(json(HttpStatus.OK, "{not-json")));

        assertThatThrownBy(() -> client.getPublicKey("kid-1").block())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void remoteFailureIsTranslatedToIllegalStateException() {
        JwksClient client = client(request -> Mono.error(new RuntimeException("connection refused")));

        assertThatThrownBy(() -> client.getPublicKey("kid-1").block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Impossible de charger le JWKS");
    }

    @Test
    void jwksHttpErrorIsTranslatedToIllegalStateException() {
        JwksClient client = client(request -> Mono.just(json(HttpStatus.INTERNAL_SERVER_ERROR, "oops")));

        assertThatThrownBy(() -> client.getPublicKey("kid-1").block())
                .isInstanceOf(IllegalStateException.class);
    }
}
