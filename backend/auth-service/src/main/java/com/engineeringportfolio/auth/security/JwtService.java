package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {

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
        return Jwts.parser()
                .verifyWith(keyProvider.getPublicKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public long getAccessTokenExpirationSeconds() {
        return properties.jwt().accessTokenExpirationSeconds();
    }
}
