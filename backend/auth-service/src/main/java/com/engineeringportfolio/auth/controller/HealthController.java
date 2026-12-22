package com.engineeringportfolio.auth.controller;

import com.engineeringportfolio.auth.security.TokenRevocationService;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@Tag(name = "Health", description = "Sondes de vivacité et de disponibilité (Kubernetes / Monitoring)")
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final TokenRevocationService tokenRevocationService;

    public HealthController(JdbcTemplate jdbcTemplate, TokenRevocationService tokenRevocationService) {
        this.jdbcTemplate = jdbcTemplate;
        this.tokenRevocationService = tokenRevocationService;
    }

    @Operation(summary = "Liveness probe")
    @GetMapping("/health/live")
    public ResponseEntity<Map<String, String>> liveness() {
        return ResponseEntity.ok(Map.of("status", "UP", "service", "auth-service"));
    }

    @Hidden
    @GetMapping("/")
    public org.springframework.web.servlet.view.RedirectView index() {
        return new org.springframework.web.servlet.view.RedirectView("/api-hub.html");
    }

    @Operation(summary = "Readiness probe (vérifie PostgreSQL et Redis)")
    @GetMapping("/health/ready")
    public ResponseEntity<Map<String, String>> readiness() {
        boolean databaseUp;
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            databaseUp = true;
        } catch (Exception ex) {
            databaseUp = false;
        }

        boolean redisAvailable = tokenRevocationService.isRedisAvailable();
        boolean redisReady = tokenRevocationService.isReady();

        if (!databaseUp || !redisReady) {
            Map<String, String> body = new LinkedHashMap<>();
            body.put("status", "DOWN");
            body.put("database", databaseUp ? "UP" : "DOWN");
            body.put("redis", redisAvailable ? "UP" : "DOWN");
            body.put("service", "auth-service");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
        }

        Map<String, String> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("database", "UP");
        body.put("redis", redisAvailable ? "UP" : "LOCAL_FALLBACK_DEV_ONLY");
        body.put("service", "auth-service");
        return ResponseEntity.ok(body);
    }
}