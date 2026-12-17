package com.engineeringportfolio.auth.controller;

import com.engineeringportfolio.auth.config.AuthProperties;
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
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;

@RestController
public class AuthController {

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

    @PostMapping("/api/v1/auth/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthSessionResult result = authService.register(request);
        ResponseCookie refreshCookie = buildRefreshCookie(result.rawRefreshToken(),
                Duration.ofSeconds(properties.jwt().refreshTokenExpirationSeconds()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .body(result.response());
    }

    @PostMapping("/api/v1/auth/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthSessionResult result = authService.login(request);
        ResponseCookie refreshCookie = buildRefreshCookie(result.rawRefreshToken(),
                Duration.ofSeconds(properties.jwt().refreshTokenExpirationSeconds()));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .body(result.response());
    }

    @PostMapping("/api/v1/auth/refresh")
    public ResponseEntity<AuthResponse> refresh(HttpServletRequest request) {
        String rawToken = resolveRefreshToken(request);
        AuthSessionResult result = authService.refresh(rawToken);
        ResponseCookie refreshCookie = buildRefreshCookie(result.rawRefreshToken(),
                Duration.ofSeconds(properties.jwt().refreshTokenExpirationSeconds()));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .body(result.response());
    }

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

        ResponseCookie clearCookie = buildRefreshCookie("", Duration.ZERO);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, clearCookie.toString())
                .build();
    }

    @GetMapping("/api/v1/auth/me")
    public ResponseEntity<UserDto> me(@AuthenticationPrincipal AuthPrincipal principal) {
        return ResponseEntity.ok(authService.getCurrentUser(principal.userId()));
    }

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
}
