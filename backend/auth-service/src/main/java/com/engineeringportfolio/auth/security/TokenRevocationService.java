package com.engineeringportfolio.auth.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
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

    public TokenRevocationService(ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
    }

    public void revokeAccessToken(String jti, Duration remainingTtl) {
        if (jti == null || jti.isBlank() || remainingTtl.isNegative() || remainingTtl.isZero()) {
            return;
        }
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis != null) {
            try {
                redis.opsForValue().set(KEY_PREFIX + jti, "revoked", remainingTtl);
                return;
            } catch (Exception ex) {
                log.debug("Redis unavailable while revoking jti={}, falling back to local store: {}", jti, ex.getMessage());
            }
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
                log.debug("Redis unavailable while checking jti={}, checking local store: {}", jti, ex.getMessage());
            }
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

    private void purgeExpiredLocalEntries() {
        Instant now = Instant.now();
        localFallbackStore.entrySet().removeIf(entry -> entry.getValue().isBefore(now));
    }
}
