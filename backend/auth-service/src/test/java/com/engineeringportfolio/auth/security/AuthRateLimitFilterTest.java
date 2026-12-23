package com.engineeringportfolio.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthRateLimitFilterTest {

    private Environment env(boolean trustForwarded) {
        Environment env = mock(Environment.class);
        when(env.getProperty("app.rate-limit.login-per-minute", "20")).thenReturn("20");
        when(env.getProperty("app.rate-limit.register-per-minute", "10")).thenReturn("10");
        when(env.getProperty("app.rate-limit.refresh-per-minute", "30")).thenReturn("30");
        when(env.getProperty("app.rate-limit.trust-forwarded-headers", "false")).thenReturn(String.valueOf(trustForwarded));
        when(env.getProperty("app.rate-limit.trusted-proxies", "127.0.0.1,::1")).thenReturn("127.0.0.1,::1");
        return env;
    }

    @Test
    void ignoresSpoofedXffByDefault() throws Exception {
        Environment environment = env(false);
        ClientIpResolver resolver = new ClientIpResolver(environment);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("203.0.113.10");
        req.addHeader("X-Forwarded-For", "198.51.100.77");

        assertEquals("203.0.113.10", resolver.resolve(req));
    }

    @Test
    void trustsXffOnlyFromTrustedProxyWhenEnabled() throws Exception {
        Environment environment = env(true);
        ClientIpResolver resolver = new ClientIpResolver(environment);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("127.0.0.1");
        req.addHeader("X-Forwarded-For", "198.51.100.77, 127.0.0.1");

        assertEquals("198.51.100.77", resolver.resolve(req));
    }

    @Test
    void ignoresXffFromUntrustedRemoteEvenWhenEnabled() throws Exception {
        Environment environment = env(true);
        ClientIpResolver resolver = new ClientIpResolver(environment);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("203.0.113.10");
        req.addHeader("X-Forwarded-For", "198.51.100.77");

        assertEquals("203.0.113.10", resolver.resolve(req));
    }
}