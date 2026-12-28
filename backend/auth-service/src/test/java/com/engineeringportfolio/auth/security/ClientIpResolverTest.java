package com.engineeringportfolio.auth.security;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ClientIpResolverTest {

    @Test
    void returnsRemoteAddrWhenForwardedHeadersNotTrusted() {
        Environment env = mock(Environment.class);
        when(env.getProperty("app.rate-limit.trust-forwarded-headers", "false")).thenReturn("false");
        when(env.getProperty("app.rate-limit.trusted-proxies", "127.0.0.1,::1")).thenReturn("127.0.0.1,::1");

        ClientIpResolver resolver = new ClientIpResolver(env);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("203.0.113.5");
        req.addHeader("X-Forwarded-For", "10.0.0.1");

        assertEquals("203.0.113.5", resolver.resolve(req));
    }

    @Test
    void returnsRemoteAddrWhenRemoteAddrIsNotTrustedProxy() {
        Environment env = mock(Environment.class);
        when(env.getProperty("app.rate-limit.trust-forwarded-headers", "false")).thenReturn("true");
        when(env.getProperty("app.rate-limit.trusted-proxies", "127.0.0.1,::1")).thenReturn("127.0.0.1,::1");

        ClientIpResolver resolver = new ClientIpResolver(env);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("203.0.113.5");
        req.addHeader("X-Forwarded-For", "10.0.0.1");

        assertEquals("203.0.113.5", resolver.resolve(req));
    }

    @Test
    void usesXffWhenRemoteAddrIsTrustedProxy() {
        Environment env = mock(Environment.class);
        when(env.getProperty("app.rate-limit.trust-forwarded-headers", "false")).thenReturn("true");
        when(env.getProperty("app.rate-limit.trusted-proxies", "127.0.0.1,::1")).thenReturn("127.0.0.1,::1");

        ClientIpResolver resolver = new ClientIpResolver(env);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("127.0.0.1");
        req.addHeader("X-Forwarded-For", "203.0.113.5");

        assertEquals("203.0.113.5", resolver.resolve(req));
    }

    @Test
    void skipsMultipleTrustedProxiesInXff() {
        Environment env = mock(Environment.class);
        when(env.getProperty("app.rate-limit.trust-forwarded-headers", "false")).thenReturn("true");
        when(env.getProperty("app.rate-limit.trusted-proxies", "127.0.0.1,::1")).thenReturn("127.0.0.1,10.0.0.0/8");

        ClientIpResolver resolver = new ClientIpResolver(env);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("127.0.0.1");
        req.addHeader("X-Forwarded-For", "10.0.0.1, 10.0.0.2, 203.0.113.5");

        assertEquals("203.0.113.5", resolver.resolve(req));
    }

    @Test
    void rejectsSpoofedXffWhenNotTrusted() {
        Environment env = mock(Environment.class);
        when(env.getProperty("app.rate-limit.trust-forwarded-headers", "false")).thenReturn("false");
        when(env.getProperty("app.rate-limit.trusted-proxies", "127.0.0.1,::1")).thenReturn("127.0.0.1,::1");

        ClientIpResolver resolver = new ClientIpResolver(env);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("203.0.113.5");
        req.addHeader("X-Forwarded-For", "1.2.3.4");

        assertEquals("203.0.113.5", resolver.resolve(req));
    }

    @Test
    void returnsUnknownWhenRemoteAddrIsNull() {
        Environment env = mock(Environment.class);
        when(env.getProperty("app.rate-limit.trust-forwarded-headers", "false")).thenReturn("false");
        when(env.getProperty("app.rate-limit.trusted-proxies", "127.0.0.1,::1")).thenReturn("127.0.0.1,::1");

        ClientIpResolver resolver = new ClientIpResolver(env);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr(null);

        assertEquals("unknown", resolver.resolve(req));
    }
}
