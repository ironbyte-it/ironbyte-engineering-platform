package com.engineeringportfolio.auth.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
public class TokenRevocationService {

    private static final Logger log = LoggerFactory.getLogger(TokenRevocationService.class);
    private static final String KEY_PREFIX = "auth:revoked:jti:";

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;

    public TokenRevocationService(ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
    }

    public void revokeAccessToken(String jti, Duration remainingTtl) {
        if (jti == null || jti.isBlank() || remainingTtl.isNegative() || remainingTtl.isZero()) {
            return;
        }
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return;
        }
        try {
            redis.opsForValue().set(KEY_PREFIX + jti, "revoked", remainingTtl);
        } catch (Exception ex) {
            log.warn("Redis unavailable while revoking jti={}: {}", jti, ex.getMessage());
        }
    }

    public boolean isAccessTokenRevoked(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redis.hasKey(KEY_PREFIX + jti));
        } catch (Exception ex) {
            log.warn("Redis unavailable while checking jti={}: {}", jti, ex.getMessage());
            return false;
        }
    }
}
