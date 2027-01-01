package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Service;

import java.security.PublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {

    private static final String REQUIRED_ALGORITHM = "RS256";

    private final JwtKeyProvider keyProvider;
    private final AuthProperties properties;

    public JwtService(JwtKeyProvider keyProvider, AuthProperties properties) {
        this.keyProvider = keyProvider;
        this.properties = properties;
    }

    public String generateAccessToken(User user) {
        Instant now = Instant.now();
        long ttlSeconds = properties.jwt().accessTokenExpirationSeconds();
        Instant expiresAt = now.plusSeconds(ttlSeconds);

        return Jwts.builder()
                .header().keyId(keyProvider.getKeyId()).and()
                .id(UUID.randomUUID().toString())
                .issuer(properties.jwt().issuer())
                .audience().add(requiredAudience()).and()
                .subject(String.valueOf(user.getId()))
                .claim("email", user.getEmail())
                .claim("username", user.getUsername())
                .claim("role", user.getRole().getClientValue())
                .claim("authorities", new String[]{user.getRole().getSpringAuthority()})
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(keyProvider.getPrivateKey(), Jwts.SIG.RS256)
                .compact();
    }

    public Claims parseAndValidate(String token) {
        // Resolve the verification key from the JWT kid so tokens signed by a retired
        // (overlap) key stay verifiable until they expire, while the active key keeps signing.
        Jws<Claims> jws = Jwts.parser()
                .keyLocator(header -> {
                    if (header instanceof JwsHeader jwsHeader) {
                        return lookupPublicKey(jwsHeader.getKeyId());
                    }
                    return null;
                })
                .requireIssuer(properties.jwt().issuer())
                .requireAudience(requiredAudience())
                .build()
                .parseSignedClaims(token);

        String alg = jws.getHeader().getAlgorithm();
        if (!REQUIRED_ALGORITHM.equals(alg)) {
            throw new JwtException("Unsupported JWT algorithm: " + alg);
        }
        String kid = jws.getHeader().getKeyId();
        if (kid == null || kid.isBlank() || lookupPublicKey(kid) == null) {
            throw new JwtException("Unexpected or missing JWT kid");
        }

        Claims claims = jws.getPayload();
        if (claims.getId() == null || claims.getId().isBlank()
                || claims.getSubject() == null || claims.getSubject().isBlank()
                || claims.getExpiration() == null
                || claims.getIssuedAt() == null) {
            throw new JwtException("Missing required JWT claims (jti, sub, exp, iat)");
        }

        return claims;
    }

    public long getAccessTokenExpirationSeconds() {
        return properties.jwt().accessTokenExpirationSeconds();
    }

    private PublicKey lookupPublicKey(String kid) {
        if (kid == null || kid.isBlank()) {
            return null;
        }
        PublicKey key = keyProvider.getPublicKey(kid);
        if (key == null && kid.equals(keyProvider.getKeyId())) {
            // Compatibility for mocked providers in unit tests that only stub getPublicKey().
            key = keyProvider.getPublicKey();
        }
        return key;
    }

    private String requiredAudience() {
        String audience = properties.jwt().audience();
        if (audience == null || audience.isBlank()) {
            audience = properties.jwt().issuer();
        }
        if (audience == null || audience.isBlank()) {
            throw new IllegalStateException("app.jwt.audience is not configured");
        }
        return audience.trim();
    }
}