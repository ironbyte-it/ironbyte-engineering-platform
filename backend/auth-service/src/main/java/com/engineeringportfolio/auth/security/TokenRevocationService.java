package com.engineeringportfolio.auth.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class TokenRevocationService {

    private static final Logger log = LoggerFactory.getLogger(TokenRevocationService.class);
    private static final String KEY_PREFIX = "auth:revoked:jti:";

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final Map<String, Instant> localFallbackStore = new ConcurrentHashMap<>();
    private final boolean allowLocalFallback;

    public TokenRevocationService(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            Environment environment
    ) {
        this.redisTemplateProvider = redisTemplateProvider;
        boolean profileAllowsFallback = environment.acceptsProfiles(Profiles.of("local", "test"));
        boolean propAllowsFallback = Boolean.parseBoolean(
                environment.getProperty("app.redis.allow-local-fallback", "false")
        );
        this.allowLocalFallback = profileAllowsFallback || propAllowsFallback;
    }

    public void revokeAccessToken(String jti, Duration remainingTtl) {
        if (jti == null || jti.isBlank() || remainingTtl == null
                || remainingTtl.isNegative() || remainingTtl.isZero()) {
            return;
        }

        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis != null) {
            try {
                redis.opsForValue().set(KEY_PREFIX + jti, "revoked", remainingTtl);
                return;
            } catch (Exception ex) {
                if (!allowLocalFallback) {
                    log.error("Redis unavailable while revoking jti={} in strict mode", jti, ex);
                    throw new RevocationStoreUnavailableException("Token revocation store unavailable", ex);
                }
                log.warn("Redis unavailable while revoking jti={}, using local fallback (dev/test only): {}",
                        jti, ex.getMessage());
            }
        } else if (!allowLocalFallback) {
            log.error("RedisTemplate unavailable while revoking jti={} in strict mode", jti);
            throw new RevocationStoreUnavailableException("Token revocation store not configured");
        } else {
            log.warn("RedisTemplate unavailable while revoking jti={}, using local fallback (dev/test only)", jti);
        }

        purgeExpiredLocalEntries();
        localFallbackStore.put(jti, Instant.now().plus(remainingTtl));
    }

    public boolean isAccessTokenRevoked(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }

        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis != null) {
            try {
                return Boolean.TRUE.equals(redis.hasKey(KEY_PREFIX + jti));
            } catch (Exception ex) {
                if (!allowLocalFallback) {
                    log.error("Redis unavailable while checking revocation for jti={} in strict mode", jti, ex);
                    throw new RevocationStoreUnavailableException("Token revocation store unavailable", ex);
                }
                log.warn("Redis unavailable while checking jti={}, checking local fallback (dev/test only): {}",
                        jti, ex.getMessage());
            }
        } else if (!allowLocalFallback) {
            log.error("RedisTemplate unavailable while checking revocation for jti={} in strict mode", jti);
            throw new RevocationStoreUnavailableException("Token revocation store not configured");
        }

        Instant expiresAt = localFallbackStore.get(jti);
        if (expiresAt == null) {
            return false;
        }
        if (expiresAt.isBefore(Instant.now())) {
            localFallbackStore.remove(jti);
            return false;
        }
        return true;
    }

    public boolean isRedisAvailable() {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return false;
        }
        try {
            String pong = redis.execute((RedisCallback<String>) connection -> connection.ping());
            return "PONG".equalsIgnoreCase(pong);
        } catch (Exception ex) {
            log.warn("Redis health check failed: {}", ex.getMessage());
            return false;
        }
    }

    public boolean isReady() {
        if (isRedisAvailable()) {
            return true;
        }
        return allowLocalFallback;
    }

    public boolean isLocalFallbackAllowed() {
        return allowLocalFallback;
    }

    private void purgeExpiredLocalEntries() {
        Instant now = Instant.now();
        localFallbackStore.entrySet().removeIf(entry -> entry.getValue().isBefore(now));
    }
}