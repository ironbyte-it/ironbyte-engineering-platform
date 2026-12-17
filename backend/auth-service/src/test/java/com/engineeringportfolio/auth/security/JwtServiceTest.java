package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.entity.Role;
import com.engineeringportfolio.auth.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private AuthProperties defaultProps() {
        return new AuthProperties(
                new AuthProperties.Jwt(
                        "https://api.othmanechaikhi.cv",
                        "test-kid-1",
                        900,
                        604800,
                        null,
                        null,
                        null,
                        null,
                        true
                ),
                new AuthProperties.Cookie("refresh_token", false, "Strict", "/api/v1/auth"),
                new AuthProperties.Kafka(false, "auth.user.registered.v1"),
                new AuthProperties.Cors(List.of("http://localhost:4200")),
                new AuthProperties.BootstrapAdmin(false, "Admin", "", "")
        );
    }

    @Test
    void generatesAndVerifiesRs256TokenAndJwks() {
        AuthProperties props = defaultProps();
        JwtKeyProvider keyProvider = new JwtKeyProvider(props);
        JwtService jwtService = new JwtService(keyProvider, props);

        User user = new User();
        user.setId(42L);
        user.setUsername("Othmane");
        user.setEmail("othmane@example.com");
        user.setRole(Role.ADMIN);

        String token = jwtService.generateAccessToken(user);
        Claims claims = jwtService.parseAndValidate(token);

        assertThat(claims.getSubject()).isEqualTo("42");
        assertThat(claims.get("email", String.class)).isEqualTo("othmane@example.com");
        assertThat(claims.get("username", String.class)).isEqualTo("Othmane");
        assertThat(claims.get("role", String.class)).isEqualTo("admin");
        assertThat(claims.getId()).isNotBlank();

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

        User user = new User();
        user.setId(1L);
        user.setUsername("Tester");
        user.setEmail("tester@example.com");
        user.setRole(Role.USER);

        String token = jwtService.generateAccessToken(user);
        String tampered = token.substring(0, token.length() - 4) + "abcd";

        assertThatThrownBy(() -> jwtService.parseAndValidate(tampered))
                .isInstanceOf(JwtException.class);
    }
}
