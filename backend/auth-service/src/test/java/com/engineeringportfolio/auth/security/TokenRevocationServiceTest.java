package com.engineeringportfolio.auth.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class TokenRevocationServiceTest {

    private static final String KEY_PREFIX = "auth:revoked:jti:";

    @SuppressWarnings("unchecked")
    private ObjectProvider<StringRedisTemplate> providerOf(StringRedisTemplate template) {
        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(template);
        return provider;
    }

    @Test
    void localProfileAllowsFallbackWhenRedisFails() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new RuntimeException("Redis down"));
        when(redis.hasKey(anyString())).thenThrow(new RuntimeException("Redis down"));

        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of("local", "test"))).thenReturn(true);
        when(env.getProperty("app.redis.allow-local-fallback", "false")).thenReturn("false");

        TokenRevocationService service = new TokenRevocationService(providerOf(redis), env);

        assertTrue(service.isLocalFallbackAllowed());
        service.revokeAccessToken("jti-local", Duration.ofMinutes(5));
        assertTrue(service.isAccessTokenRevoked("jti-local"));
    }

    @Test
    void prodProfileFailsClosedWhenRedisIsUnavailable() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.hasKey(anyString())).thenThrow(new RuntimeException("Redis down"));
        when(redis.opsForValue()).thenThrow(new RuntimeException("Redis down"));

        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of("local", "test"))).thenReturn(false);
        when(env.getProperty("app.redis.allow-local-fallback", "false")).thenReturn("false");

        TokenRevocationService service = new TokenRevocationService(providerOf(redis), env);

        assertFalse(service.isLocalFallbackAllowed());
        assertThrows(RevocationStoreUnavailableException.class,
                () -> service.isAccessTokenRevoked("jti-prod"));
        assertThrows(RevocationStoreUnavailableException.class,
                () -> service.revokeAccessToken("jti-prod", Duration.ofMinutes(5)));
    }

    @Test
    void redisWorkingPathUsesRedisNotLocalStore() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(redis.hasKey(KEY_PREFIX + "jti-ok")).thenReturn(true);
        when(redis.hasKey(KEY_PREFIX + "jti-missing")).thenReturn(false);

        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of("local", "test"))).thenReturn(false);
        when(env.getProperty("app.redis.allow-local-fallback", "false")).thenReturn("false");

        TokenRevocationService service = new TokenRevocationService(providerOf(redis), env);

        assertTrue(service.isAccessTokenRevoked("jti-ok"));
        assertFalse(service.isAccessTokenRevoked("jti-missing"));
        verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
    }
}