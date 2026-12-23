package com.engineeringportfolio.auth.controller;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.config.OpenApiConfig;
import com.engineeringportfolio.auth.dto.ApiErrorResponse;
import com.engineeringportfolio.auth.dto.AuthResponse;
import com.engineeringportfolio.auth.dto.LoginRequest;
import com.engineeringportfolio.auth.dto.RefreshTokenRequest;
import com.engineeringportfolio.auth.dto.RegisterRequest;
import com.engineeringportfolio.auth.dto.UserDto;
import com.engineeringportfolio.auth.security.AuthPrincipal;
import com.engineeringportfolio.auth.security.JwtKeyProvider;
import com.engineeringportfolio.auth.service.AuthService;
import com.engineeringportfolio.auth.service.AuthService.AuthSessionResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;

@RestController
@Tag(name = "Authentication", description = "Endpoints d'inscription, connexion JWT RS256, rotation refresh token, profil et JWKS")
public class AuthController {

    public static final String CSRF_COOKIE_NAME = "csrf_token";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final AuthService authService;
    private final JwtKeyProvider jwtKeyProvider;
    private final AuthProperties properties;
    private final ObjectMapper objectMapper;

    public AuthController(
            AuthService authService,
            JwtKeyProvider jwtKeyProvider,
            AuthProperties properties,
            ObjectMapper objectMapper
    ) {
        this.authService = authService;
        this.jwtKeyProvider = jwtKeyProvider;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Operation(summary = "Créer un compte utilisateur", description = "Enregistre un utilisateur avec le rôle USER, émet un JWT RS256 et pose un cookie HttpOnly refresh_token + cookie CSRF.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Compte créé"),
            @ApiResponse(responseCode = "409", description = "Email déjà utilisé", content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "422", description = "Erreur de validation", content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    @PostMapping("/api/v1/auth/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthSessionResult result = authService.register(request);
        Duration maxAge = Duration.ofSeconds(properties.jwt().refreshTokenExpirationSeconds());
        ResponseCookie refreshCookie = buildRefreshCookie(result.rawRefreshToken(), maxAge);
        ResponseCookie csrfCookie = buildCsrfCookie(generateCsrfToken(), maxAge);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString(), csrfCookie.toString())
                .body(result.response());
    }

    @Operation(summary = "Authentifier un utilisateur", description = "Vérifie les identifiants (BCrypt), retourne un accessToken JWT RS256 et pose les cookies refresh_token + CSRF.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Authentification réussie"),
            @ApiResponse(responseCode = "401", description = "Identifiants invalides", content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    @PostMapping("/api/v1/auth/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthSessionResult result = authService.login(request);
        Duration maxAge = Duration.ofSeconds(properties.jwt().refreshTokenExpirationSeconds());
        ResponseCookie refreshCookie = buildRefreshCookie(result.rawRefreshToken(), maxAge);
        ResponseCookie csrfCookie = buildCsrfCookie(generateCsrfToken(), maxAge);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString(), csrfCookie.toString())
                .body(result.response());
    }

    @Operation(summary = "Rafraîchir la session", description = "Effectue une rotation du refresh_token (cookie HttpOnly ou corps JSON) et détecte toute réutilisation.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Nouveau couple accessToken / refresh_token émis"),
            @ApiResponse(responseCode = "401", description = "Refresh token invalide, expiré ou révoqué", content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    @PostMapping("/api/v1/auth/refresh")
    public ResponseEntity<AuthResponse> refresh(HttpServletRequest request) {
        String rawToken = resolveRefreshToken(request);
        AuthSessionResult result = authService.refresh(rawToken);
        Duration maxAge = Duration.ofSeconds(properties.jwt().refreshTokenExpirationSeconds());
        ResponseCookie refreshCookie = buildRefreshCookie(result.rawRefreshToken(), maxAge);
        ResponseCookie csrfCookie = buildCsrfCookie(generateCsrfToken(), maxAge);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString(), csrfCookie.toString())
                .body(result.response());
    }

    @Operation(summary = "Déconnexion", description = "Révoque le refresh_token en base et place le jti de l'accessToken dans la liste noire Redis.")
    @ApiResponse(responseCode = "204", description = "Session révoquée")
    @PostMapping("/api/v1/auth/logout")
    public ResponseEntity<Void> logout(
            HttpServletRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader
    ) {
        String rawRefreshToken = resolveRefreshToken(request);
        String bearerToken = null;
        if (authorizationHeader != null && authorizationHeader.startsWith("Bearer ")) {
            bearerToken = authorizationHeader.substring(7).trim();
        }
        authService.logout(rawRefreshToken, bearerToken);

        ResponseCookie clearRefresh = buildRefreshCookie("", Duration.ZERO);
        ResponseCookie clearCsrf = buildCsrfCookie("", Duration.ZERO);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, clearRefresh.toString(), clearCsrf.toString())
                .build();
    }

    @Operation(summary = "Profil de l'utilisateur connecté", security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Profil utilisateur retourné"),
            @ApiResponse(responseCode = "401", description = "JWT absent, invalide ou révoqué", content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "Utilisateur introuvable", content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    @GetMapping("/api/v1/auth/me")
    public ResponseEntity<UserDto> me(@AuthenticationPrincipal AuthPrincipal principal) {
        return ResponseEntity.ok(authService.getCurrentUser(principal.userId()));
    }

    @Operation(summary = "Clés publiques JWKS (RS256)", description = "Exposition de la clé publique RSA pour permettre à l'API Gateway de vérifier les JWT sans contacter la base.")
    @GetMapping({"/api/v1/auth/.well-known/jwks.json", "/.well-known/jwks.json"})
    public ResponseEntity<Map<String, Object>> jwks() {
        return ResponseEntity.ok(jwtKeyProvider.getJwkSet());
    }

    private String resolveRefreshToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            String cookieName = properties.cookie().name();
            String fromCookie = Arrays.stream(cookies)
                    .filter(c -> cookieName.equals(c.getName()))
                    .map(Cookie::getValue)
                    .findFirst()
                    .orElse(null);
            if (fromCookie != null && !fromCookie.isBlank()) {
                return fromCookie;
            }
        }
        if (request.getContentLengthLong() > 0
                && request.getContentType() != null
                && request.getContentType().toLowerCase().contains(MediaType.APPLICATION_JSON_VALUE)) {
            try {
                RefreshTokenRequest body = objectMapper.readValue(request.getInputStream(), RefreshTokenRequest.class);
                return body != null ? body.refreshToken() : null;
            } catch (IOException ignored) {
                return null;
            }
        }
        return null;
    }

    private ResponseCookie buildRefreshCookie(String value, Duration maxAge) {
        AuthProperties.Cookie cookie = properties.cookie();
        return ResponseCookie.from(cookie.name(), value)
                .httpOnly(true)
                .secure(cookie.secure())
                .sameSite(cookie.sameSite())
                .path(cookie.path())
                .maxAge(maxAge)
                .build();
    }

    private ResponseCookie buildCsrfCookie(String value, Duration maxAge) {
        AuthProperties.Cookie cookie = properties.cookie();
        return ResponseCookie.from(CSRF_COOKIE_NAME, value)
                .httpOnly(false)
                .secure(cookie.secure())
                .sameSite(cookie.sameSite())
                .path(cookie.path())
                .maxAge(maxAge)
                .build();
    }

    private String generateCsrfToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}