package com.engineeringportfolio.gateway.health;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Sondes de santé Kubernetes/load-balancer exposées sans authentification.
 *
 * <p>Les sondes Actuator ({@code /actuator/health/liveness} et
 * {@code /actuator/health/readiness}) restent disponibles ; ces alias stables
 * {@code /health/live} et {@code /health/ready} simplifient les probes d'infrastructure.
 */
@RestController
public class HealthController {

    private static final Map<String, String> UP = Map.of("status", "UP");

    @GetMapping("/health/live")
    public Map<String, String> live() {
        return UP;
    }

    @GetMapping("/health/ready")
    public Map<String, String> ready() {
        return UP;
    }
}
