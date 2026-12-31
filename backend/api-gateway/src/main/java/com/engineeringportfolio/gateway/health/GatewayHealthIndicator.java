package com.engineeringportfolio.gateway.health;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Simple health indicator for the API Gateway itself.
 *
 * <p>Reports UP when the application context started successfully. In a later phase this
 * will also verify reachability of the auth-service JWKS endpoint and Redis.
 */
@Component
public class GatewayHealthIndicator implements HealthIndicator {

    @Override
    public Health health() {
        return Health.up()
                .withDetail("service", "api-gateway")
                .withDetail("version", "0.0.1-SNAPSHOT")
                .build();
    }
}
