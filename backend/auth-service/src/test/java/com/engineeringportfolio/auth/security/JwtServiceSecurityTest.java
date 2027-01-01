package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.AuthProperties;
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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtServiceSecurityTest {

    private static final String ISSUER = "https://api.test.local";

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
        when(jwt.accessTokenExpirationSeconds()).thenReturn(900L);

        jwtService = new JwtService(keyProvider, properties);
    }

    @Test
    void acceptsValidTokenWithExpectedIssuer() {
        String token = Jwts.builder()
                .header().keyId("test-kid").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .subject("42")
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();

        assertNotNull(jwtService.parseAndValidate(token));
    }

    @Test
    void rejectsTokenWithWrongIssuer() {
        String token = Jwts.builder()
                .header().keyId("test-kid").and()
                .id(UUID.randomUUID().toString())
                .issuer("https://evil.example")
                .subject("42")
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();

        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(token));
    }

    @Test
    void rejectsTokenMissingOrWithUnexpectedKid() {
        String missingKid = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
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
                .subject("42")
                .issuedAt(Date.from(Instant.now().minusSeconds(3600)))
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();

        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(token));
    }

    @Test
    void rejectsNonRs256Algorithm() {
        String token = Jwts.builder()
                .header().keyId("test-kid").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .subject("42")
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(privateKey, Jwts.SIG.RS512)
                .compact();

        assertThrows(JwtException.class, () -> jwtService.parseAndValidate(token));
    }
}