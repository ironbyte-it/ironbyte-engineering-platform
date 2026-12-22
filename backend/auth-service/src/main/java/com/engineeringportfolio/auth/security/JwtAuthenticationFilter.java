package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.entity.User;
import com.engineeringportfolio.auth.repository.UserRepository;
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
import java.time.Instant;
import java.util.List;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final TokenRevocationService tokenRevocationService;
    private final ObjectProvider<UserRepository> userRepositoryProvider;

    public JwtAuthenticationFilter(
            JwtService jwtService,
            TokenRevocationService tokenRevocationService,
            ObjectProvider<UserRepository> userRepositoryProvider
    ) {
        this.jwtService = jwtService;
        this.tokenRevocationService = tokenRevocationService;
        this.userRepositoryProvider = userRepositoryProvider;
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

        try {
            Claims claims = jwtService.parseAndValidate(token);
            String jti = claims.getId();

            try {
                if (tokenRevocationService.isAccessTokenRevoked(jti)) {
                    SecurityContextHolder.clearContext();
                    filterChain.doFilter(request, response);
                    return;
                }
            } catch (RevocationStoreUnavailableException ex) {
                SecurityContextHolder.clearContext();
                writeServiceUnavailable(request, response, "REVOCATION_STORE_UNAVAILABLE",
                        "Authentication revocation store is temporarily unavailable");
                return;
            }

            Long userId = Long.parseLong(claims.getSubject());
            String email = claims.get("email", String.class);
            String username = claims.get("username", String.class);
            String role = claims.get("role", String.class);

            UserRepository userRepository = userRepositoryProvider.getIfAvailable();
            if (userRepository != null) {
                User currentUser = userRepository.findById(userId).orElse(null);
                if (currentUser == null || !currentUser.isEnabled()) {
                    SecurityContextHolder.clearContext();
                    filterChain.doFilter(request, response);
                    return;
                }
                String currentRole = currentUser.getRole().getClientValue();
                if (role == null || !role.equalsIgnoreCase(currentRole)) {
                    SecurityContextHolder.clearContext();
                    filterChain.doFilter(request, response);
                    return;
                }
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
            SecurityContextHolder.clearContext();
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
        String body = """
                {
                  "timestamp": "%s",
                  "status": 503,
                  "error": "Service Unavailable",
                  "code": "%s",
                  "message": "%s",
                  "path": "%s"
                }
                """.formatted(Instant.now(), code, message, request.getRequestURI());
        response.getWriter().write(body);
    }
}