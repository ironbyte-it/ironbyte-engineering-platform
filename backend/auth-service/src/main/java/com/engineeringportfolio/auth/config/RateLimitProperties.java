package com.engineeringportfolio.auth.config;

import com.engineeringportfolio.auth.security.TrustedProxy;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Typed and validated rate-limit configuration ({@code app.rate-limit.*}).
 *
 * <p>Invalid values (non-positive limits, malformed CIDRs, /0 wildcard, trust enabled
 * without any trusted proxy) fail application startup instead of silently disabling or
 * falling back to a hard-coded limit.
 */
@ConfigurationProperties(prefix = "app.rate-limit")
@Validated
public record RateLimitProperties(
        @Min(1) @Max(1_000_000) int loginPerMinute,
        @Min(1) @Max(1_000_000) int loginAccountPer15Minutes,
        @Min(1) @Max(1_000_000) int registerPerMinute,
        @Min(1) @Max(1_000_000) int refreshPerMinute,
        boolean trustForwardedHeaders,
        List<@NotBlank String> trustedProxies
) {
    public RateLimitProperties {
        if (loginPerMinute <= 0 || loginAccountPer15Minutes <= 0
                || registerPerMinute <= 0 || refreshPerMinute <= 0) {
            throw new IllegalArgumentException("Rate limit values must be positive integers");
        }
        trustedProxies = trustedProxies == null ? List.of() : List.copyOf(trustedProxies);
        TrustedProxy.parseAll(trustedProxies);
        if (trustForwardedHeaders && trustedProxies.isEmpty()) {
            throw new IllegalArgumentException(
                    "app.rate-limit.trusted-proxies must not be empty when forwarded headers are trusted");
        }
    }
}
