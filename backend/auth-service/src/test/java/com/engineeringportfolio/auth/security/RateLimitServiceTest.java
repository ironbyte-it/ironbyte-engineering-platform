package com.engineeringportfolio.auth.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimitServiceTest {

    @SuppressWarnings("unchecked")
    private ObjectProvider<StringRedisTemplate> providerWithRedisDown() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(), any(List.class), any(Object[].class)))
                .thenThrow(new RuntimeException("Redis down"));

        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(redis);
        return provider;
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
    void limitZeroOrNegativeAlwaysAllows() {
        RateLimitService service = new RateLimitService(providerWithRedisDown(),
                envWithProfiles("local", "test"));

        assertTrue(service.tryConsume("key", 0, Duration.ofMinutes(1)));
        assertTrue(service.tryConsume("key", -1, Duration.ofMinutes(1)));
    }

    @SuppressWarnings("unchecked")
    private Environment envWithProfiles(String... profiles) {
        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of(profiles))).thenReturn(true);
        return env;
    }
}
