package com.engineeringportfolio.gateway.security;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Configuration de sécurité WebFlux pour l'API Gateway.
 *
 * <p>Les filtres personnalisés s'exécutent avant la chaîne Spring Security (ordre -100
 * par défaut), dans cet ordre :
 * <ol>
 *   <li>{@code CorrelationIdFilter} (-1000)</li>
 *   <li>{@code SecurityHeadersFilter} (-950)</li>
 *   <li>{@code RateLimitFilter} (-800)</li>
 *   <li>{@code JwtValidationFilter} (-700) — validation RS256 via JWKS</li>
 *   <li>{@code TokenRevocationCheckFilter} (-600) — vérification Redis du JTI</li>
 * </ol>
 *
 * <p>L'authentification et l'autorisation par route sont assurées par ces filtres custom
 * (réponses 401/403/429/503 au format RFC 7807). Spring Security centralise ici le CORS
 * (origines exactes, jamais {@code *} avec credentials), désactive CSRF / HTTP Basic /
 * form login (API stateless) et laisse passer les requêtes déjà contrôlées en amont.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityWebFilterChain springSecurityFilterChain(ServerHttpSecurity http,
                                                             CorsConfigurationSource corsConfigurationSource) {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                // API stateless : pas de session, CSRF géré par l'auth-service via cookie + header
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                // L'autorisation par route est déjà appliquée par JwtValidationFilter ;
                // Spring Security ne doit pas rejeter une requête validée par nos filtres.
                .authorizeExchange(exchanges -> exchanges.anyExchange().permitAll());
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(GatewayProperties properties) {
        List<String> allowedOrigins = resolveAllowedOrigins(properties);
        if (allowedOrigins.stream().anyMatch(origin -> origin.contains("*"))) {
            throw new IllegalStateException(
                    "app.cors.allowed-origins must contain exact origins (wildcards are forbidden with credentials)");
        }

        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Correlation-ID", "X-CSRF-Token"));
        config.setExposedHeaders(List.of("Retry-After", "X-Correlation-ID"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    private List<String> resolveAllowedOrigins(GatewayProperties properties) {
        if (properties == null || properties.cors() == null || properties.cors().allowedOrigins() == null) {
            return List.of();
        }
        return properties.cors().allowedOrigins().stream()
                .filter(origin -> origin != null && !origin.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }
}
