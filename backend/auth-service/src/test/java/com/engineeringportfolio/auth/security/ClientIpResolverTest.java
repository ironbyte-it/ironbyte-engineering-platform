package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.RateLimitProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ClientIpResolverTest {

    static RateLimitProperties props(boolean trustForwardedHeaders, String... trustedProxies) {
        return new RateLimitProperties(20, 10, 10, 30, trustForwardedHeaders, List.of(trustedProxies));
    }

    @Test
    void returnsRemoteAddrWhenForwardedHeadersNotTrusted() {
        ClientIpResolver resolver = new ClientIpResolver(props(false, "127.0.0.1", "::1"));

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("203.0.113.5");
        req.addHeader("X-Forwarded-For", "10.0.0.1");

        assertEquals("203.0.113.5", resolver.resolve(req));
    }

    @Test
    void returnsRemoteAddrWhenRemoteAddrIsNotTrustedProxy() {
        ClientIpResolver resolver = new ClientIpResolver(props(true, "127.0.0.1", "::1"));

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("203.0.113.5");
        req.addHeader("X-Forwarded-For", "10.0.0.1");

        assertEquals("203.0.113.5", resolver.resolve(req));
    }

    @Test
    void usesXffWhenRemoteAddrIsTrustedProxy() {
        ClientIpResolver resolver = new ClientIpResolver(props(true, "127.0.0.1", "::1"));

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("127.0.0.1");
        req.addHeader("X-Forwarded-For", "203.0.113.5");

        assertEquals("203.0.113.5", resolver.resolve(req));
    }

    @Test
    void skipsMultipleTrustedProxiesInXff() {
        ClientIpResolver resolver = new ClientIpResolver(props(true, "127.0.0.1", "10.0.0.0/8"));

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("127.0.0.1");
        req.addHeader("X-Forwarded-For", "10.0.0.1, 10.0.0.2, 203.0.113.5");

        assertEquals("203.0.113.5", resolver.resolve(req));
    }

    @Test
    void rejectsSpoofedXffWhenNotTrusted() {
        ClientIpResolver resolver = new ClientIpResolver(props(false, "127.0.0.1", "::1"));

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("203.0.113.5");
        req.addHeader("X-Forwarded-For", "1.2.3.4");

        assertEquals("203.0.113.5", resolver.resolve(req));
    }

    @Test
    void returnsUnknownWhenRemoteAddrIsNull() {
        ClientIpResolver resolver = new ClientIpResolver(props(false, "127.0.0.1", "::1"));

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr(null);

        assertEquals("unknown", resolver.resolve(req));
    }

    @Test
    void malformedXffEntryFallsBackToTrustedChainRatherThanSpoofedValue() {
        ClientIpResolver resolver = new ClientIpResolver(props(true, "127.0.0.1"));

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("127.0.0.1");
        req.addHeader("X-Forwarded-For", "not-an-ip, 203.0.113.7");

        assertEquals("203.0.113.7", resolver.resolve(req));
    }

    @Test
    void oversizedXffHeaderIsIgnored() {
        ClientIpResolver resolver = new ClientIpResolver(props(true, "127.0.0.1"));
        String huge = "203.0.113.5, ".repeat(200) + "127.0.0.1";

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("127.0.0.1");
        req.addHeader("X-Forwarded-For", huge);

        assertEquals("127.0.0.1", resolver.resolve(req));
    }

    @Test
    void invalidTrustedProxyCidrIsRejectedInsteadOfSilentlyIgnored() {
        assertThrows(IllegalArgumentException.class,
                () -> new RateLimitProperties(20, 10, 10, 30, true, List.of("127.0.0.1", "not-a-cidr")));
        assertThrows(IllegalArgumentException.class,
                () -> new RateLimitProperties(20, 10, 10, 30, true, List.of("10.0.0.0/33")));
        assertThrows(IllegalArgumentException.class,
                () -> new RateLimitProperties(20, 10, 10, 30, true, List.of("0.0.0.0/0")));
        assertThrows(IllegalArgumentException.class,
                () -> new RateLimitProperties(20, 10, 10, 30, true, List.of()));
    }
}
