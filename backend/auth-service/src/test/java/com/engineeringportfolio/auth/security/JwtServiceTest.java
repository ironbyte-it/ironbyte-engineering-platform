package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.entity.Role;
import com.engineeringportfolio.auth.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String ISSUER = "https://api.othmanechaikhi.cv";
    private static final String AUDIENCE = "engineering-portfolio-api";

    private AuthProperties props(String publicPem, List<String> retiredKeys) {
        return new AuthProperties(
                new AuthProperties.Jwt(
                        ISSUER,
                        AUDIENCE,
                        "test-kid-1",
                        900,
                        604800,
                        null,
                        publicPem,
                        null,
                        null,
                        publicPem == null,
                        retiredKeys
                ),
                new AuthProperties.Cookie("refresh_token", false, "Strict", "/api/v1/auth"),
                new AuthProperties.Kafka(false, "auth.user.registered.v1"),
                new AuthProperties.Cors(List.of("http://localhost:4200")),
                new AuthProperties.BootstrapAdmin(false, "Admin", "", "")
        );
    }

    private AuthProperties defaultProps() {
        AuthProperties base = props(null, List.of());
        return new AuthProperties(
                new AuthProperties.Jwt(
                        ISSUER, AUDIENCE, "test-kid-1", 900, 604800,
                        null, null, null, null, true, List.of()
                ),
                base.cookie(), base.kafka(), base.cors(), base.bootstrapAdmin()
        );
    }

    private static User user(long id) {
        User user = new User();
        user.setId(id);
        user.setUsername("Othmane");
        user.setEmail("othmane@example.com");
        user.setRole(Role.ADMIN);
        return user;
    }

    private static String toPublicPem(KeyPair pair) {
        String b64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8))
                .encodeToString(pair.getPublic().getEncoded());
        return "-----BEGIN PUBLIC KEY-----\n" + b64 + "\n-----END PUBLIC KEY-----";
    }

    @Test
    void generatesAndVerifiesRs256TokenWithAudienceAndJwks() {
        AuthProperties props = defaultProps();
        JwtKeyProvider keyProvider = new JwtKeyProvider(props);
        JwtService jwtService = new JwtService(keyProvider, props);

        String token = jwtService.generateAccessToken(user(42L));
        Claims claims = jwtService.parseAndValidate(token);

        assertThat(claims.getSubject()).isEqualTo("42");
        assertThat(claims.get("email", String.class)).isEqualTo("othmane@example.com");
        assertThat(claims.get("username", String.class)).isEqualTo("Othmane");
        assertThat(claims.get("role", String.class)).isEqualTo("admin");
        assertThat(claims.getId()).isNotBlank();
        assertThat(claims.getAudience()).containsExactly(AUDIENCE);

        Map<String, Object> jwks = keyProvider.getJwkSet();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> keys = (List<Map<String, Object>>) jwks.get("keys");
        assertThat(keys).hasSize(1);
        assertThat(keys.get(0)).containsEntry("kty", "RSA").containsEntry("alg", "RS256").containsEntry("kid", "test-kid-1");
    }

    @Test
    void rejectsTamperedToken() {
        AuthProperties props = defaultProps();
        JwtService jwtService = new JwtService(new JwtKeyProvider(props), props);

        String token = jwtService.generateAccessToken(user(1L));
        String tampered = token.substring(0, token.length() - 4) + "abcd";

        assertThatThrownBy(() -> jwtService.parseAndValidate(tampered))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void acceptsUnexpiredTokenSignedByRetiredKeyAndPublishesBothKeysInJwks() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair retiredPair = generator.generateKeyPair();

        AuthProperties props = props(null, List.of("retired-kid=" + toPublicPem(retiredPair)));
        JwtKeyProvider keyProvider = new JwtKeyProvider(props);
        JwtService jwtService = new JwtService(keyProvider, props);

        Instant now = Instant.now();
        String retiredToken = Jwts.builder()
                .header().keyId("retired-kid").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .subject("7")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(300)))
                .signWith(retiredPair.getPrivate(), Jwts.SIG.RS256)
                .compact();

        Claims claims = jwtService.parseAndValidate(retiredToken);
        assertThat(claims.getSubject()).isEqualTo("7");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> keys = (List<Map<String, Object>>) keyProvider.getJwkSet().get("keys");
        assertThat(keys).extracting(k -> k.get("kid")).containsExactly("test-kid-1", "retired-kid");
    }

    @Test
    void rejectsTokenSignedWithKeyNotPresentInKeyRing() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair unknownPair = generator.generateKeyPair();

        AuthProperties props = defaultProps();
        JwtService jwtService = new JwtService(new JwtKeyProvider(props), props);
        Instant now = Instant.now();
        String unknownToken = Jwts.builder()
                .header().keyId("unknown-kid").and()
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .subject("7")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(300)))
                .signWith(unknownPair.getPrivate(), Jwts.SIG.RS256)
                .compact();

        assertThatThrownBy(() -> jwtService.parseAndValidate(unknownToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsRetiredKeyEntryConflictingWithActiveKid() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair retiredPair = generator.generateKeyPair();
        AuthProperties props = props(null, List.of("test-kid-1=" + toPublicPem(retiredPair)));

        assertThatThrownBy(() -> new JwtKeyProvider(props))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("conflicts");
    }
}
