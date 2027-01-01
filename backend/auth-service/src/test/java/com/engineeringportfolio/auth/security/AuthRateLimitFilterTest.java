package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.RateLimitProperties;
import com.engineeringportfolio.auth.service.AuthMetricsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthRateLimitFilterTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    private AuthRateLimitFilter filter(RateLimitService rateLimitService,
                                       RateLimitProperties properties,
                                       AuthMetricsService metrics) {
        return new AuthRateLimitFilter(rateLimitService, properties, objectMapper, metrics);
    }

    @Test
    void ignoresSpoofedXffByDefault() throws Exception {
        RateLimitService rateLimitService = mock(RateLimitService.class);
        when(rateLimitService.tryConsume(any(), anyInt(), any())).thenReturn(true);
        AuthMetricsService metrics = mock(AuthMetricsService.class);
        AuthRateLimitFilter filter = filter(rateLimitService, ClientIpResolverTest.props(false, "127.0.0.1"), metrics);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("203.0.113.10");
        req.addHeader("X-Forwarded-For", "198.51.100.77");
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        verify(rateLimitService).tryConsume(eq("auth:rl:login:203.0.113.10"), eq(20), eq(Duration.ofMinutes(1)));
        assertEquals(200, res.getStatus());
    }

    @Test
    void trustsXffOnlyFromTrustedProxyWhenEnabled() throws Exception {
        RateLimitService rateLimitService = mock(RateLimitService.class);
        when(rateLimitService.tryConsume(any(), anyInt(), any())).thenReturn(true);
        AuthMetricsService metrics = mock(AuthMetricsService.class);
        AuthRateLimitFilter filter = filter(rateLimitService, ClientIpResolverTest.props(true, "127.0.0.1"), metrics);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("127.0.0.1");
        req.addHeader("X-Forwarded-For", "198.51.100.77, 127.0.0.1");
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        verify(rateLimitService).tryConsume(eq("auth:rl:login:198.51.100.77"), eq(20), eq(Duration.ofMinutes(1)));
    }

    @Test
    void ignoresXffFromUntrustedRemoteEvenWhenEnabled() throws Exception {
        RateLimitService rateLimitService = mock(RateLimitService.class);
        when(rateLimitService.tryConsume(any(), anyInt(), any())).thenReturn(true);
        AuthMetricsService metrics = mock(AuthMetricsService.class);
        AuthRateLimitFilter filter = filter(rateLimitService, ClientIpResolverTest.props(true, "127.0.0.1"), metrics);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("203.0.113.10");
        req.addHeader("X-Forwarded-For", "198.51.100.77");
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        verify(rateLimitService).tryConsume(eq("auth:rl:login:203.0.113.10"), eq(20), eq(Duration.ofMinutes(1)));
    }

    @Test
    void usesTypedLimitsPerBucketAndReturns429WhenExceeded() throws Exception {
        RateLimitProperties properties = new RateLimitProperties(5, 7, 3, 9, false, List.of("127.0.0.1"));
        RateLimitService rateLimitService = mock(RateLimitService.class);
        when(rateLimitService.tryConsume(eq("auth:rl:register:203.0.113.10"), eq(3), any())).thenReturn(false);
        AuthMetricsService metrics = mock(AuthMetricsService.class);
        AuthRateLimitFilter filter = filter(rateLimitService, properties, metrics);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/register");
        req.setRemoteAddr("203.0.113.10");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertEquals(429, res.getStatus());
        assertEquals("60", res.getHeader("Retry-After"));
        assertEquals("RATE_LIMIT_EXCEEDED", objectMapper.readTree(res.getContentAsString()).get("code").asText());
        assertNull(chain.getRequest());
        verify(metrics).incrementRateLimitRejected();
    }

    @Test
    void returns503WhenRateLimitStoreUnavailable() throws Exception {
        RateLimitService rateLimitService = mock(RateLimitService.class);
        when(rateLimitService.tryConsume(any(), anyInt(), any()))
                .thenThrow(new RateLimitStoreUnavailableException("Redis down"));
        AuthMetricsService metrics = mock(AuthMetricsService.class);
        AuthRateLimitFilter filter = filter(rateLimitService, ClientIpResolverTest.props(false, "127.0.0.1"), metrics);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("203.0.113.10");
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        assertEquals(503, res.getStatus());
        assertEquals("RATE_LIMIT_STORE_UNAVAILABLE", objectMapper.readTree(res.getContentAsString()).get("code").asText());
    }
}
