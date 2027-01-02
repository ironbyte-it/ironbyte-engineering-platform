package com.engineeringportfolio.auth.config;

import com.engineeringportfolio.auth.service.UserCacheService;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.concurrent.TimeUnit;

import com.github.benmanes.caffeine.cache.Caffeine;

/**
 * Cache configuration for the auth service.
 *
 * <p>The {@code user} cache stores user status/role for a short TTL (default 60s) to avoid
 * a database round-trip on every authenticated request. It is evicted explicitly when an
 * account is disabled or a role changes.
 */
@Configuration
@EnableCaching
public class CacheConfig {

    @Bean
    public CacheManager cacheManager(CacheProperties cacheProperties) {
        CaffeineCache userCache = new CaffeineCache(
                UserCacheService.USER_CACHE,
                Caffeine.newBuilder()
                        .expireAfterWrite(cacheProperties.userTtlSeconds(), TimeUnit.SECONDS)
                        .maximumSize(10_000)
                        .recordStats()
                        .build()
        );
        SimpleCacheManager cacheManager = new SimpleCacheManager();
        cacheManager.setCaches(List.of(userCache));
        return cacheManager;
    }

    @ConfigurationProperties(prefix = "app.cache")
    public record CacheProperties(long userTtlSeconds) {}
}
