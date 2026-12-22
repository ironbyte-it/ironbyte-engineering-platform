package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CsrfOriginFilterTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    private AuthProperties propertiesWithOrigins(List<String> origins) {
        AuthProperties.Cors cors = new AuthProperties.Cors(origins);
        return new AuthProperties(null, null, null, cors, null);
    }

    @Test
    void allowsAllowedOriginOnRefresh() throws Exception {
        AuthProperties props = propertiesWithOrigins(List.of("http://localhost:4200"));
        Environment env = mock(Environment.class);
        CsrfOriginFilter filter = new CsrfOriginFilter(props, env, objectMapper);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        req.addHeader("Origin", "http://localhost:4200");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertEquals(200, res.getStatus());
        assertEquals(req, chain.getRequest());
    }

    @Test
    void rejectsDisallowedOriginOnRefresh() throws Exception {
        AuthProperties props = propertiesWithOrigins(List.of("http://localhost:4200"));
        Environment env = mock(Environment.class);
        CsrfOriginFilter filter = new CsrfOriginFilter(props, env, objectMapper);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        req.addHeader("Origin", "https://evil.example");
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        assertEquals(403, res.getStatus());
    }

    @Test
    void rejectsMissingOriginInProd() throws Exception {
        AuthProperties props = propertiesWithOrigins(List.of("https://app.example"));
        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of("local", "test"))).thenReturn(false);
        CsrfOriginFilter filter = new CsrfOriginFilter(props, env, objectMapper);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/logout");
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        assertEquals(403, res.getStatus());
    }

    @Test
    void allowsMissingOriginInTestProfile() throws Exception {
        AuthProperties props = propertiesWithOrigins(List.of("http://localhost:4200"));
        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of("local", "test"))).thenReturn(true);
        CsrfOriginFilter filter = new CsrfOriginFilter(props, env, objectMapper);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/logout");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertEquals(200, res.getStatus());
        assertEquals(req, chain.getRequest());
    }
}