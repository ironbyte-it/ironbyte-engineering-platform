package com.engineeringportfolio.auth.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RateLimitServiceTest {

    @SuppressWarnings("unchecked")
    private ObjectProvider<StringRedisTemplate> providerOf(StringRedisTemplate redis) {
        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(redis);
        return provider;
    }

    private ObjectProvider<StringRedisTemplate> providerWithRedisDown() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenThrow(new RuntimeException("Redis down"));
        return providerOf(redis);
    }

    @Test
    void localFallbackAllowsRequestsWithinLimit() {
        RateLimitService service = new RateLimitService(providerWithRedisDown(),
                envWithProfiles("local", "test"));

        assertTrue(service.tryConsume("key-1", 5, Duration.ofMinutes(1)));
        assertTrue(service.tryConsume("key-1", 5, Duration.ofMinutes(1)));
        assertTrue(service.tryConsume("key-1", 5, Duration.ofMinutes(1)));
        assertTrue(service.tryConsume("key-1", 5, Duration.ofMinutes(1)));
        assertTrue(service.tryConsume("key-1", 5, Duration.ofMinutes(1)));
        assertFalse(service.tryConsume("key-1", 5, Duration.ofMinutes(1)));
    }

    @Test
    void differentKeysHaveIndependentCounters() {
        RateLimitService service = new RateLimitService(providerWithRedisDown(),
                envWithProfiles("local", "test"));

        assertTrue(service.tryConsume("key-a", 1, Duration.ofMinutes(1)));
        assertFalse(service.tryConsume("key-a", 1, Duration.ofMinutes(1)));
        assertTrue(service.tryConsume("key-b", 1, Duration.ofMinutes(1)));
    }

    @Test
    void nonPositiveLimitFailsClosedInsteadOfDisablingRateLimit() {
        RateLimitService service = new RateLimitService(providerWithRedisDown(),
                envWithProfiles("local", "test"));

        assertThrows(IllegalArgumentException.class, () -> service.tryConsume("key", 0, Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class, () -> service.tryConsume("key", -1, Duration.ofMinutes(1)));
    }

    @Test
    void strictProfileFailsClosedWhenRedisErrors() {
        RateLimitService service = new RateLimitService(providerWithRedisDown(), envWithProfiles("prod"));

        assertThrows(RateLimitStoreUnavailableException.class,
                () -> service.tryConsume("key", 5, Duration.ofMinutes(1)));
    }

    @Test
    void strictProfileFailsClosedWhenRedisTemplateMissing() {
        RateLimitService service = new RateLimitService(providerOf(null), envWithProfiles("prod"));

        assertThrows(RateLimitStoreUnavailableException.class,
                () -> service.tryConsume("key", 5, Duration.ofMinutes(1)));
    }

    @Test
    void nullRedisScriptResultFailsClosed() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenReturn(null);
        RateLimitService service = new RateLimitService(providerOf(redis), envWithProfiles("prod"));

        assertThrows(RateLimitStoreUnavailableException.class,
                () -> service.tryConsume("key", 5, Duration.ofMinutes(1)));
    }

    @Test
    void redisCounterIsSharedAcrossServiceInstances() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenReturn(1L, 2L, 3L);
        RateLimitService instanceA = new RateLimitService(providerOf(redis), envWithProfiles("prod"));
        RateLimitService instanceB = new RateLimitService(providerOf(redis), envWithProfiles("prod"));

        assertTrue(instanceA.tryConsume("auth:rl:login:203.0.113.9", 2, Duration.ofMinutes(1)));
        assertTrue(instanceB.tryConsume("auth:rl:login:203.0.113.9", 2, Duration.ofMinutes(1)));
        assertFalse(instanceA.tryConsume("auth:rl:login:203.0.113.9", 2, Duration.ofMinutes(1)));
        verify(redis, never()).opsForValue();
    }

    @SuppressWarnings("unchecked")
    private Environment envWithProfiles(String... profiles) {
        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of(profiles))).thenReturn(true);
        return env;
    }
}
