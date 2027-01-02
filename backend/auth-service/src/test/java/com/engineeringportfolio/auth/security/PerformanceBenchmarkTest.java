package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.entity.Role;
import com.engineeringportfolio.auth.entity.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.DisplayName;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.jsonwebtoken.Jwts;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Performance benchmark tests to establish a baseline before optimization.
 *
 * <p>These tests measure latency for security-critical operations and record
 * p50/p95/p99 percentiles. They are NOT assertions on absolute thresholds —
 * the values are logged so operators can track regressions over time.
 */
@DisplayName("Performance benchmarks")
class PerformanceBenchmarkTest {

    private static final int WARMUP = 5;
    private static final int ITERATIONS = 50;

    private static double percentile(List<Duration> sorted, double p) {
        if (sorted.isEmpty()) return 0;
        int idx = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        idx = Math.max(0, Math.min(idx, sorted.size() - 1));
        return sorted.get(idx).toNanos() / 1_000_000.0; // ms
    }

    @RepeatedTest(1)
    @DisplayName("BCrypt verification latency (cost 12)")
    void bcryptVerificationLatency() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
        String hash = encoder.encode("StrongPass123!");

        // Warmup
        for (int i = 0; i < WARMUP; i++) {
            encoder.matches("StrongPass123!", hash);
        }

        List<Duration> latencies = new ArrayList<>(ITERATIONS);
        for (int i = 0; i < ITERATIONS; i++) {
            long start = System.nanoTime();
            encoder.matches("StrongPass123!", hash);
            latencies.add(Duration.ofNanos(System.nanoTime() - start));
        }

        Collections.sort(latencies);
        double p50 = percentile(latencies, 50);
        double p95 = percentile(latencies, 95);
        double p99 = percentile(latencies, 99);
        double avg = latencies.stream().mapToDouble(Duration::toNanos).average().orElse(0) / 1_000_000.0;

        System.out.printf(
                "BCrypt verify (cost=12): avg=%.2fms p50=%.2fms p95=%.2fms p99=%.2fms%n",
                avg, p50, p95, p99
        );

        // Sanity: BCrypt should complete well under 2 seconds per verification
        assertTrue(p99 < 2000, "p99 BCrypt verification should be under 2000ms");
    }

    @RepeatedTest(1)
    @DisplayName("JWT generation + verification latency (RS256)")
    void jwtLatency() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        RSAPrivateKey privateKey = (RSAPrivateKey) keyPair.getPrivate();
        RSAPublicKey publicKey = (RSAPublicKey) keyPair.getPublic();

        String issuer = "https://api.test.local";

        // Warmup
        for (int i = 0; i < WARMUP; i++) {
            String token = Jwts.builder()
                    .id("jti-warmup")
                    .issuer(issuer)
                    .subject("42")
                    .claim("role", "user")
                    .issuedAt(new java.util.Date())
                    .expiration(new java.util.Date(System.currentTimeMillis() + 900_000))
                    .signWith(privateKey, Jwts.SIG.RS256)
                    .compact();
            io.jsonwebtoken.Jwts.parser()
                    .verifyWith(publicKey)
                    .build()
                    .parseSignedClaims(token);
        }

        List<Duration> genLatencies = new ArrayList<>(ITERATIONS);
        List<Duration> verifyLatencies = new ArrayList<>(ITERATIONS);

        for (int i = 0; i < ITERATIONS; i++) {
            long genStart = System.nanoTime();
            String token = Jwts.builder()
                    .id("jti-" + i)
                    .issuer(issuer)
                    .subject("42")
                    .claim("role", "user")
                    .issuedAt(new java.util.Date())
                    .expiration(new java.util.Date(System.currentTimeMillis() + 900_000))
                    .signWith(privateKey, Jwts.SIG.RS256)
                    .compact();
            genLatencies.add(Duration.ofNanos(System.nanoTime() - genStart));

            long verStart = System.nanoTime();
            io.jsonwebtoken.Claims claims = io.jsonwebtoken.Jwts.parser()
                    .verifyWith(publicKey)
                    .requireIssuer(issuer)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            verifyLatencies.add(Duration.ofNanos(System.nanoTime() - verStart));
            assertNotNull(claims.getSubject());
        }

        Collections.sort(genLatencies);
        Collections.sort(verifyLatencies);

        double genAvg = genLatencies.stream().mapToDouble(Duration::toNanos).average().orElse(0) / 1_000_000.0;
        double verAvg = verifyLatencies.stream().mapToDouble(Duration::toNanos).average().orElse(0) / 1_000_000.0;

        System.out.printf(
                "JWT generate (RS256): avg=%.2fms p50=%.2fms p95=%.2fms p99=%.2fms | " +
                "verify: avg=%.2fms p50=%.2fms p95=%.2fms p99=%.2fms%n",
                genAvg, percentile(genLatencies, 50), percentile(genLatencies, 95), percentile(genLatencies, 99),
                verAvg, percentile(verifyLatencies, 50), percentile(verifyLatencies, 95), percentile(verifyLatencies, 99)
        );

        // Sanity thresholds
        assertTrue(percentile(genLatencies, 99) < 100, "JWT generate p99 should be under 100ms");
        assertTrue(percentile(verifyLatencies, 99) < 100, "JWT verify p99 should be under 100ms");
    }

    @Test
    @DisplayName("User entity construction is lightweight")
    void userEntityConstruction() {
        long start = System.nanoTime();
        for (int i = 0; i < 10_000; i++) {
            User user = new User();
            user.setId((long) i);
            user.setUsername("user-" + i);
            user.setEmail("user-" + i + "@example.com");
            user.setRole(Role.USER);
            user.setEnabled(true);
        }
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        System.out.printf("User entity x10000: %dms%n", elapsed.toMillis());
        assertTrue(elapsed.toMillis() < 500, "Constructing 10k User entities should be under 500ms");
    }
}
