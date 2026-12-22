package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.dto.ApiErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.List;

public class CsrfOriginFilter extends OncePerRequestFilter {

    private final AuthProperties properties;
    private final Environment environment;
    private final ObjectMapper objectMapper;

    public CsrfOriginFilter(AuthProperties properties, Environment environment, ObjectMapper objectMapper) {
        this.properties = properties;
        this.environment = environment;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean cookieEndpoint = "/api/v1/auth/refresh".equals(path) || "/api/v1/auth/logout".equals(path);

        if (!cookieEndpoint || "GET".equalsIgnoreCase(request.getMethod()) || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        List<String> allowedOrigins = properties.cors() != null && properties.cors().allowedOrigins() != null
                ? properties.cors().allowedOrigins()
                : List.of();

        String origin = request.getHeader("Origin");
        if (origin != null && !origin.isBlank()) {
            if (!isAllowedOrigin(origin, allowedOrigins)) {
                writeForbidden(response, request, "CSRF_ORIGIN_REJECTED",
                        "Origin is not allowed for cookie-authenticated endpoint");
                return;
            }
        } else {
            String referer = request.getHeader("Referer");
            if (referer != null && !referer.isBlank()) {
                String refererOrigin = extractOrigin(referer);
                if (refererOrigin == null || !isAllowedOrigin(refererOrigin, allowedOrigins)) {
                    writeForbidden(response, request, "CSRF_REFERER_REJECTED",
                            "Referer origin is not allowed for cookie-authenticated endpoint");
                    return;
                }
            } else {
                boolean localOrTest = environment.acceptsProfiles(Profiles.of("local", "test"));
                if (!localOrTest) {
                    writeForbidden(response, request, "CSRF_MISSING_ORIGIN",
                            "Origin or Referer header is required for cookie-authenticated endpoint");
                    return;
                }
            }
        }

        filterChain.doFilter(request, response);
    }

    private boolean isAllowedOrigin(String candidate, List<String> allowedOrigins) {
        return allowedOrigins.stream().anyMatch(allowed -> allowed.equalsIgnoreCase(candidate.trim()));
    }

    private String extractOrigin(String referer) {
        try {
            URI uri = URI.create(referer);
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            int port = uri.getPort();
            if (port == -1) {
                return uri.getScheme() + "://" + uri.getHost();
            }
            return uri.getScheme() + "://" + uri.getHost() + ":" + port;
        } catch (Exception ex) {
            return null;
        }
    }

    private void writeForbidden(
            HttpServletResponse response,
            HttpServletRequest request,
            String code,
            String message
    ) throws IOException {
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiErrorResponse error = new ApiErrorResponse(
                Instant.now(),
                HttpStatus.FORBIDDEN.value(),
                HttpStatus.FORBIDDEN.getReasonPhrase(),
                code,
                message,
                request.getRequestURI(),
                List.of()
        );
        objectMapper.writeValue(response.getOutputStream(), error);
    }
}