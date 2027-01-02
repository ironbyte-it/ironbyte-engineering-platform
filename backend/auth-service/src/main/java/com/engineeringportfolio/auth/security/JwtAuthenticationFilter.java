package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.entity.User;
import com.engineeringportfolio.auth.repository.UserRepository;
import com.engineeringportfolio.auth.service.AuthMetricsService;
import com.engineeringportfolio.auth.service.UserCacheService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final TokenRevocationService tokenRevocationService;
    private final UserCacheService userCacheService;
    private final ObjectProvider<UserRepository> userRepositoryProvider;
    private final AuthMetricsService metrics;
    private final ObjectMapper objectMapper;

    public JwtAuthenticationFilter(
            JwtService jwtService,
            TokenRevocationService tokenRevocationService,
            UserCacheService userCacheService,
            ObjectProvider<UserRepository> userRepositoryProvider,
            AuthMetricsService metrics,
            ObjectMapper objectMapper
    ) {
        this.jwtService = jwtService;
        this.tokenRevocationService = tokenRevocationService;
        this.userCacheService = userCacheService;
        this.userRepositoryProvider = userRepositoryProvider;
        this.metrics = metrics;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = header.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            filterChain.doFilter(request, response);
            return;
        }

        var sample = metrics.startJwtValidation();
        boolean rejected = false;
        try {
            Claims claims = jwtService.parseAndValidate(token);
            String jti = claims.getId();

            try {
                if (tokenRevocationService.isAccessTokenRevoked(jti)) {
                    rejected = true;
                    SecurityContextHolder.clearContext();
                    filterChain.doFilter(request, response);
                    return;
                }
            } catch (RevocationStoreUnavailableException ex) {
                rejected = true;
                SecurityContextHolder.clearContext();
                writeServiceUnavailable(request, response, "REVOCATION_STORE_UNAVAILABLE",
                        "Authentication revocation store is temporarily unavailable");
                return;
            }

            Long userId = Long.parseLong(claims.getSubject());
            String email = claims.get("email", String.class);
            String username = claims.get("username", String.class);
            String role = claims.get("role", String.class);

            // Use short-lived cache to avoid a DB round-trip on every authenticated request.
            // Cache is evicted on account disablement or role change.
            UserCacheService.CachedUserState cached = userCacheService.getUserState(userId);
            if (cached == null || !cached.enabled()) {
                SecurityContextHolder.clearContext();
                filterChain.doFilter(request, response);
                return;
            }
            String currentRole = cached.role().getClientValue();
            if (role == null || !role.equalsIgnoreCase(currentRole)) {
                SecurityContextHolder.clearContext();
                filterChain.doFilter(request, response);
                return;
            }

            String springAuthority = "admin".equalsIgnoreCase(role) ? "ROLE_ADMIN" : "ROLE_USER";

            AuthPrincipal principal = new AuthPrincipal(userId, email, username, role);
            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    principal,
                    token,
                    List.of(new SimpleGrantedAuthority(springAuthority))
            );
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (JwtException | IllegalArgumentException ex) {
            rejected = true;
            SecurityContextHolder.clearContext();
        } finally {
            metrics.stopJwtValidation(sample, rejected);
        }

        filterChain.doFilter(request, response);
    }

    private void writeServiceUnavailable(
            HttpServletRequest request,
            HttpServletResponse response,
            String code,
            String message
    ) throws IOException {
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("timestamp", Instant.now().toString());
        payload.put("status", HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        payload.put("error", "Service Unavailable");
        payload.put("code", code);
        payload.put("message", message);
        payload.put("path", request.getRequestURI());
        // Serialize with Jackson so request paths containing quotes/backslashes stay valid JSON.
        objectMapper.writeValue(response.getWriter(), payload);
    }
}
