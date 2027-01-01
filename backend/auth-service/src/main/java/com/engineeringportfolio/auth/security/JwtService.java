package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Service;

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
        Jws<Claims> jws = Jwts.parser()
                .verifyWith(keyProvider.getPublicKey())
                .requireIssuer(properties.jwt().issuer())
                .build()
                .parseSignedClaims(token);

        String alg = jws.getHeader().getAlgorithm();
        if (!REQUIRED_ALGORITHM.equals(alg)) {
            throw new JwtException("Unsupported JWT algorithm: " + alg);
        }
        String kid = jws.getHeader().getKeyId();
        if (kid == null || kid.isBlank() || !kid.equals(keyProvider.getKeyId())) {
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
}