package com.engineeringportfolio.auth.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class RateLimitService {

    private static final Logger log = LoggerFactory.getLogger(RateLimitService.class);

    private static final DefaultRedisScript<Long> INCR_SCRIPT = new DefaultRedisScript<>(
            "local current = redis.call('INCR', KEYS[1]); " +
            "if current == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end; " +
            "return current;",
            Long.class
    );

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final boolean allowLocalFallback;
    private final Map<String, LocalWindow> localStore = new ConcurrentHashMap<>();

    public RateLimitService(ObjectProvider<StringRedisTemplate> redisTemplateProvider, Environment environment) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.allowLocalFallback = environment.acceptsProfiles(Profiles.of("local", "test"));
    }

    public boolean tryConsume(String key, int limit, Duration window) {
        if (limit <= 0) {
            // Fail closed: a non-positive limit is an invalid configuration, never "disabled".
            throw new IllegalArgumentException("Rate limit must be positive");
        }
        if (window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("Rate limit window must be positive");
        }
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis != null) {
            try {
                Long count = redis.execute(INCR_SCRIPT, List.of(key), String.valueOf(window.getSeconds()));
                if (count == null) {
                    throw new IllegalStateException("Redis rate limit script returned no result");
                }
                return count <= limit;
            } catch (Exception ex) {
                if (!allowLocalFallback) {
                    log.error("Redis unavailable while checking rate limit key={} in strict mode", key, ex);
                    throw new RateLimitStoreUnavailableException("Rate limit store unavailable", ex);
                }
                log.warn("Redis unavailable while checking rate limit key={}, using local fallback (dev/test only): {}",
                        key, ex.getMessage());
            }
        } else if (!allowLocalFallback) {
            log.error("RedisTemplate unavailable while checking rate limit key={} in strict mode", key);
            throw new RateLimitStoreUnavailableException("Rate limit store not configured");
        }

        return tryConsumeLocal(key, limit, window);
    }

    private boolean tryConsumeLocal(String key, int limit, Duration window) {
        Instant now = Instant.now();
        LocalWindow windowState = localStore.compute(key, (k, existing) -> {
            if (existing == null || existing.resetAt().isBefore(now)) {
                return new LocalWindow(1, now.plus(window));
            }
            return new LocalWindow(existing.count() + 1, existing.resetAt());
        });
        return windowState.count() <= limit;
    }

    private record LocalWindow(int count, Instant resetAt) {}
}