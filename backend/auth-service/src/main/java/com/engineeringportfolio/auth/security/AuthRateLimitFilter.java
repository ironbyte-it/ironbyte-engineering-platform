package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.dto.ApiErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;

public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final Pattern IP_PATTERN = Pattern.compile("^[0-9a-fA-F:.]{2,45}$");

    private final RateLimitService rateLimitService;
    private final Environment environment;
    private final ObjectMapper objectMapper;
    private final int loginLimitPerMinute;
    private final int registerLimitPerMinute;
    private final int refreshLimitPerMinute;

    public AuthRateLimitFilter(
            RateLimitService rateLimitService,
            Environment environment,
            ObjectMapper objectMapper
    ) {
        this.rateLimitService = rateLimitService;
        this.environment = environment;
        this.objectMapper = objectMapper;
        this.loginLimitPerMinute = Integer.parseInt(
                environment.getProperty("app.rate-limit.login-per-minute", "20")
        );
        this.registerLimitPerMinute = Integer.parseInt(
                environment.getProperty("app.rate-limit.register-per-minute", "10")
        );
        this.refreshLimitPerMinute = Integer.parseInt(
                environment.getProperty("app.rate-limit.refresh-per-minute", "30")
        );
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        String bucket;
        int limit;

        if ("/api/v1/auth/login".equals(path)) {
            bucket = "login";
            limit = loginLimitPerMinute;
        } else if ("/api/v1/auth/register".equals(path)) {
            bucket = "register";
            limit = registerLimitPerMinute;
        } else if ("/api/v1/auth/refresh".equals(path)) {
            bucket = "refresh";
            limit = refreshLimitPerMinute;
        } else {
            filterChain.doFilter(request, response);
            return;
        }

        String ip = resolveClientIp(request);
        String key = "auth:rl:" + bucket + ":" + ip;

        try {
            boolean allowed = rateLimitService.tryConsume(key, limit, Duration.ofMinutes(1));
            if (!allowed) {
                response.setHeader(HttpHeaders.RETRY_AFTER, "60");
                writeError(response, request, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMIT_EXCEEDED",
                        "Too many requests. Please try again later.");
                return;
            }
        } catch (RateLimitStoreUnavailableException ex) {
            writeError(response, request, HttpStatus.SERVICE_UNAVAILABLE, "RATE_LIMIT_STORE_UNAVAILABLE",
                    "Rate limiting service is temporarily unavailable.");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String first = forwarded.split(",")[0].trim();
            if (IP_PATTERN.matcher(first).matches()) {
                return first;
            }
        }
        String remote = request.getRemoteAddr();
        return remote != null ? remote : "unknown";
    }

    private void writeError(
            HttpServletResponse response,
            HttpServletRequest request,
            HttpStatus status,
            String code,
            String message
    ) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiErrorResponse error = new ApiErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                code,
                message,
                request.getRequestURI(),
                List.of()
        );
        objectMapper.writeValue(response.getOutputStream(), error);
    }
}