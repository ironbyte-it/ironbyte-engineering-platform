package com.engineeringportfolio.gateway.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Convertit un JWT validé en {@link JwtAuthenticationToken} avec les autorités Spring Security
 * (ROLE_USER / ROLE_ADMIN) extraites du claim "role".
 *
 * <p>En WebFlux, le converter retourne un {@link Mono}.
 */
@Component
public class JwtAuthenticationConverter implements Converter<Jwt, Mono<AbstractAuthenticationToken>> {

    @Override
    public Mono<AbstractAuthenticationToken> convert(Jwt jwt) {
        Map<String, Object> claims = jwt.getClaims();
        Object roleObj = claims.get("role");
        String role = roleObj != null ? roleObj.toString() : "USER";

        Collection<GrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("ROLE_" + role.toUpperCase())
        );

        return Mono.just(new JwtAuthenticationToken(jwt, authorities));
    }
}
