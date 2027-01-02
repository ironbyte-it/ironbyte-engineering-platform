package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.AuthProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtServiceSecurityTest {

    private static final String ISSUER = "https://api.test.local";
    private static final String AUDIENCE = "engineering-portfolio-api";

    private RSAPrivateKey privateKey;
    private RSAPublicKey publicKey;
    private JwtService jwtService;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        privateKey = (RSAPrivateKey) keyPair.getPrivate();
        publicKey = (RSAPublicKey) keyPair.getPublic();

        JwtKeyProvider keyProvider = mock(JwtKeyProvider.class);
        when(keyProvider.getPrivateKey()).thenReturn(privateKey);
        when(keyProvider.getPublicKey()).thenReturn(publicKey);
        when(keyProvider.getKeyId()).thenReturn("test-kid");

        AuthProperties properties = mock(AuthProperties.class);
        AuthProperties.Jwt jwt = mock(AuthProperties.Jwt.class);
        when(properties.jwt()).thenReturn(jwt);
        when(jwt.issuer()).thenReturn(ISSUER);
        when(jwt.audience()).thenReturn(AUDIENCE);
        when(jwt.accessTokenExpirationSeconds()).thenReturn(900L);

        jwtService = new JwtService(keyProvider, properties);
    }

    private String token(String audience, String issuer, String alg) {
        var builder = Jwts.builder()
                .header().keyId("test-kid").and()
                .id(UUID.randomUUID().toString())
                .issuer(issuer)
                .subject("42")
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plusSeconds(300)));
        if (audience != null) {
            builder.audience().add(audience).and();
        }
        return builder
                .signWith(privateKey, "RS512".equals(alg) ? Jwts.SIG.RS512 : Jwts.SIG.RS256)
                .compact();
    }

    @Test
    void acceptsValidTokenWithExpectedIssuerAndAudience() {
        String token = token(AUDIENCE, ISSUER, "RS256");

        Claims claims = jwtService.parseAndValidate(token);

        assertNotNull(claims);
        assertEquals(java.util.Set.of(AUDIENCE), claims.getAudience());
    }

    @Test
    void rejectsTokenWithWrongIssuer() {
        String token = token(AUDIENCE, "https://evil.example", "RS256");

        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(token));
    }

    @Test
    void rejectsTokenWithMissingAudience() {
        String token = token(null, ISSUER, "RS256");

        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(token));
    }

    @Test
    void rejectsTokenWithWrongAudience() {
        String token = token("another-service", ISSUER, "RS256");

        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(token));
    }

    @Test
    void rejectsTokenMissingOrWithUnexpectedKid() {
        String missingKid = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .subject("42")
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();
        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(missingKid));

        String wrongKid = Jwts.builder()
                .header().keyId("other-kid").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .subject("42")
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();
        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(wrongKid));
    }

    @Test
    void rejectsTokenMissingJti() {
        String token = Jwts.builder()
                .header().keyId("test-kid").and()
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .subject("42")
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();

        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(token));
    }

    @Test
    void rejectsExpiredToken() {
        String token = Jwts.builder()
                .header().keyId("test-kid").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .subject("42")
                .issuedAt(Date.from(Instant.now().minusSeconds(3600)))
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();

        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(token));
    }

    @Test
    void rejectsNonRs256Algorithm() {
        String token = token(AUDIENCE, ISSUER, "RS512");

        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(token));
    }

    // Regression tests for the JJWT JWE decompression memory-exhaustion advisory.
    // parseSignedClaims only accepts signed JWS tokens; encrypted JWE tokens and malformed
    // payloads must be rejected before any decompression or claim evaluation occurs.

    @Test
    void rejectsJweToken() {
        // A JWE compact serialization has 5 dot-separated segments (encrypted key, IV,
        // ciphertext, AAD, authentication tag), whereas a signed JWS has 3.
        String jwe = "eyJhbGciOiJSU0EtT0FFUCIsImVuYyI6IkExMjhHQ00ifQ."
                + "MS0SPB2hIf9xYW5vbi1pdi1mb3J0ZXN0."
                + "c2VjcmV0LWNpcGhlcnRleHQtZm9yLWZvdXJ0ZXN0."
                + "YWJjZGVm."
                + "YXV0aGVudGljYXRpb24tdGFn";
        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(jwe));
    }

    @Test
    void rejectsMalformedJwt() {
        // Malformed / empty / wrong-segment-count payloads are rejected before claim evaluation.
        assertThrows(Exception.class, () -> jwtService.parseAndValidate("not-a-jwt"));
        assertThrows(Exception.class, () -> jwtService.parseAndValidate(""));
        assertThrows(Exception.class, () -> jwtService.parseAndValidate("a.b"));
        assertThrows(Exception.class, () -> jwtService.parseAndValidate("a.b.c.d.e.f"));
        assertThrows(Exception.class, () -> jwtService.parseAndValidate("   "));
    }

    @Test
    void rejectsUnsignedJwtWithValidStructure() {
        // A syntactically well-formed 3-segment token that is not signed with a key we trust
        // must be rejected (keyLocator returns null / signature verification fails).
        String unsigned = Jwts.builder()
                .header().keyId("test-kid").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .subject("42")
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .compact(); // no signWith -> unsigned JWS
        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(unsigned));
    }
}
