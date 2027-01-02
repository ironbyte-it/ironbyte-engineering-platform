package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.dto.ApiErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * CSRF + Origin protection for cookie-authenticated endpoints ({@code /api/v1/auth/refresh}
 * and {@code /api/v1/auth/logout}).
 *
 * <p>The application uses stateless JWT (Bearer) authentication for the majority of its
 * endpoints, so Spring's session-based CSRF protection is intentionally disabled in
 * {@link com.engineeringportfolio.auth.config.SecurityConfig}. Spring CSRF is designed for
 * HttpSession-backed cookie authentication and is incompatible with a stateless JWT model.
 * Instead, this filter implements the compensating control:
 * </p>
 * <ul>
 *   <li>Strict {@code Origin} / {@code Referer} validation against the configured allowed
 *       origins (production only; {@code local} / {@test} profiles are exempted).</li>
 *   <li>Double-submit CSRF token validation for cookie-authenticated state-changing requests:
 *       the {@code csrf_token} cookie value must match the {@code X-CSRF-Token} header value
 *       (compared in constant time).</li>
 * </ul>
 *
 * <p>Bearer-only callers (no {@code refresh_token} cookie) are never required to present a CSRF
 * token, which preserves stateless JWT / Bearer API compatibility. {@code OPTIONS} (CORS
 * preflight) requests always pass through.</p>
 */
public class CsrfOriginFilter extends OncePerRequestFilter {

    private static final String CSRF_COOKIE_NAME = "csrf_token";
    private static final String CSRF_HEADER_NAME = "X-CSRF-Token";

    // Cookie-authenticated, state-changing endpoints. Login/register intentionally excluded:
    // they issue the CSRF cookie, they do not consume one.
    private static final List<String> COOKIE_ENDPOINTS = List.of(
            "/api/v1/auth/refresh",
            "/api/v1/auth/logout"
    );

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
        String method = request.getMethod();

        // CORS preflight must always pass: it carries no credentials and no CSRF material.
        if ("OPTIONS".equalsIgnoreCase(method)) {
            filterChain.doFilter(request, response);
            return;
        }

        // Stateless JWT / Bearer-only endpoints: CSRF does not apply.
        if (!isCookieEndpoint(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        // From here: cookie-authenticated state-changing endpoints (POST/PUT/DELETE/PATCH
        // on refresh/logout). Enforce Origin/Referer then double-submit CSRF. Each validation
        // writes a 403 response and returns false when it rejects the request; the chain must
        // not proceed in that case.
        if (!validateOrigin(request, response)) {
            return;
        }
        if (!validateDoubleSubmitCsrf(request, response)) {
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean isCookieEndpoint(String path) {
        return COOKIE_ENDPOINTS.contains(path);
    }

    /**
     * Returns {@code true} when the request may proceed, {@code false} when a 403 response
     * has already been written and the chain must not continue.
     */
    private boolean validateOrigin(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        List<String> allowedOrigins = properties.cors() != null && properties.cors().allowedOrigins() != null
                ? properties.cors().allowedOrigins()
                : List.of();

        String origin = request.getHeader("Origin");
        boolean originValid;
        if (origin != null && !origin.isBlank()) {
            originValid = isAllowedOrigin(origin, allowedOrigins);
        } else {
            String referer = request.getHeader("Referer");
            if (referer != null && !referer.isBlank()) {
                String refererOrigin = extractOrigin(referer);
                originValid = refererOrigin != null && isAllowedOrigin(refererOrigin, allowedOrigins);
            } else {
                // No Origin/Referer: tolerated only on local / test profiles.
                originValid = environment.acceptsProfiles(Profiles.of("local", "test"));
            }
        }

        if (!originValid) {
            writeForbidden(response, request, "CSRF_ORIGIN_REJECTED",
                    "Origin or Referer is not allowed for cookie-authenticated endpoint");
            return false;
        }
        return true;
    }

    /**
     * Returns {@code true} when the request may proceed, {@code false} when a 403 response
     * has already been written and the chain must not continue.
     */
    private boolean validateDoubleSubmitCsrf(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        boolean isTestProfile = environment.acceptsProfiles(Profiles.of("test"));
        String refreshCookieName = properties.cookie() != null ? properties.cookie().name() : "refresh_token";

        boolean hasRefreshCookie = hasCookie(request, refreshCookieName);
        String cookieToken = getCookieValue(request, CSRF_COOKIE_NAME);
        String headerToken = request.getHeader(CSRF_HEADER_NAME);
        boolean hasCsrfCookie = cookieToken != null && !cookieToken.isBlank();
        boolean hasCsrfHeader = headerToken != null && !headerToken.isBlank();

        // ------------------------------------------------------------------------
        // Scénario 1 : refresh_token cookie présent, mais aucun csrf_token.
        //   Il y a une session cookie authentifiée : la double-soumission CSRF est obligatoire.
        //   Résultat : 403 CSRF_TOKEN_INVALID.
        // ------------------------------------------------------------------------
        // Scénario 2 : refresh_token cookie présent, csrf_token cookie présent, mais
        //   X-CSRF-Token différent du cookie csrf_token.
        //   Résultat : 403 CSRF_TOKEN_INVALID.
        // ------------------------------------------------------------------------
        // Scénario 3 : aucun refresh_token cookie (appel Bearer-only sur un endpoint
        //   cookie-authentifié). Il n'y a pas de session cookie à protéger contre le CSRF ;
        //   le filtre laisse passer et l'authentification Bearer (JWT) reste responsable du
        //   contrôle d'accès. Résultat : 200 (le filtre ne bloque pas).
        // ------------------------------------------------------------------------
        // A present refresh (HttpOnly) cookie marks a cookie-authenticated session: both
        // CSRF cookie and CSRF header must be present and match.
        if (hasRefreshCookie) {
            if (!hasCsrfCookie || !hasCsrfHeader || !constantTimeEquals(cookieToken, headerToken)) {
                writeForbidden(response, request, "CSRF_TOKEN_INVALID",
                        "Missing or invalid CSRF token for cookie-authenticated endpoint");
                return false;
            }
            return true;
        }

        // Without a refresh cookie there is no cookie-authenticated session, so CSRF is not
        // required (Bearer-only callers are exempt). If CSRF material is present but
        // inconsistent in production, reject it rather than silently accepting.
        if (!isTestProfile && (hasCsrfCookie || hasCsrfHeader)) {
            if (!hasCsrfCookie || !hasCsrfHeader || !constantTimeEquals(cookieToken, headerToken)) {
                writeForbidden(response, request, "CSRF_TOKEN_INVALID",
                        "Missing or invalid CSRF token for cookie-authenticated endpoint");
                return false;
            }
        }
        return true;
    }

    private boolean hasCookie(HttpServletRequest request, String name) {
        return getCookieValue(request, name) != null;
    }

    private String getCookieValue(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        return Arrays.stream(cookies)
                .filter(c -> name.equals(c.getName()))
                .map(Cookie::getValue)
                .findFirst()
                .orElse(null);
    }

    private boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8)
        );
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
