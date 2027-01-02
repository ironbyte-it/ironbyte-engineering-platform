package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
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
        when(env.acceptsProfiles(Profiles.of("local", "test"))).thenReturn(true);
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
        when(env.acceptsProfiles(Profiles.of("test"))).thenReturn(true);
        CsrfOriginFilter filter = new CsrfOriginFilter(props, env, objectMapper);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/logout");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertEquals(200, res.getStatus());
        assertEquals(req, chain.getRequest());
    }

    @Test
    void rejectsRefreshCookieWithoutCsrfTokenInProd() throws Exception {
        AuthProperties.Cookie cookieProps = new AuthProperties.Cookie("refresh_token", true, "Strict", "/api/v1/auth");
        AuthProperties props = new AuthProperties(null, cookieProps, null, new AuthProperties.Cors(List.of("https://app.example")), null);
        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of("local", "test"))).thenReturn(false);
        when(env.acceptsProfiles(Profiles.of("test"))).thenReturn(false);
        CsrfOriginFilter filter = new CsrfOriginFilter(props, env, objectMapper);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        req.addHeader("Origin", "https://app.example");
        req.setCookies(new Cookie("refresh_token", "raw-refresh-token"));
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        assertEquals(403, res.getStatus());
    }

    @Test
    void allowsRefreshCookieWithMatchingCsrfToken() throws Exception {
        AuthProperties.Cookie cookieProps = new AuthProperties.Cookie("refresh_token", true, "Strict", "/api/v1/auth");
        AuthProperties props = new AuthProperties(null, cookieProps, null, new AuthProperties.Cors(List.of("https://app.example")), null);
        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of("local", "test"))).thenReturn(false);
        when(env.acceptsProfiles(Profiles.of("test"))).thenReturn(false);
        CsrfOriginFilter filter = new CsrfOriginFilter(props, env, objectMapper);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        req.addHeader("Origin", "https://app.example");
        req.addHeader("X-CSRF-Token", "csrf-value-123");
        req.setCookies(new Cookie("refresh_token", "raw-refresh-token"), new Cookie("csrf_token", "csrf-value-123"));
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertEquals(200, res.getStatus());
        assertEquals(req, chain.getRequest());
    }

    @Test
    void rejectsMismatchedCsrfCookieAndHeader() throws Exception {
        AuthProperties.Cookie cookieProps = new AuthProperties.Cookie("refresh_token", true, "Strict", "/api/v1/auth");
        AuthProperties props = new AuthProperties(null, cookieProps, null, new AuthProperties.Cors(List.of("https://app.example")), null);
        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of("local", "test"))).thenReturn(false);
        when(env.acceptsProfiles(Profiles.of("test"))).thenReturn(false);
        CsrfOriginFilter filter = new CsrfOriginFilter(props, env, objectMapper);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        req.addHeader("Origin", "https://app.example");
        req.addHeader("X-CSRF-Token", "header-value-456");
        req.setCookies(new Cookie("refresh_token", "raw-refresh-token"), new Cookie("csrf_token", "cookie-value-123"));
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        assertEquals(403, res.getStatus());
    }

    @Test
    void rejectsCsrfHeaderWithoutCookie() throws Exception {
        AuthProperties.Cookie cookieProps = new AuthProperties.Cookie("refresh_token", true, "Strict", "/api/v1/auth");
        AuthProperties props = new AuthProperties(null, cookieProps, null, new AuthProperties.Cors(List.of("https://app.example")), null);
        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of("local", "test"))).thenReturn(false);
        when(env.acceptsProfiles(Profiles.of("test"))).thenReturn(false);
        CsrfOriginFilter filter = new CsrfOriginFilter(props, env, objectMapper);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/logout");
        req.addHeader("Origin", "https://app.example");
        req.addHeader("X-CSRF-Token", "csrf-value-123");
        req.setCookies(new Cookie("refresh_token", "raw-refresh-token"));
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        assertEquals(403, res.getStatus());
    }

    // Scénario 3 : Bearer-only sur un endpoint cookie (refresh/logout).
    // Aucun cookie refresh_token n'est présent, donc il n'y a pas de session cookie à protéger.
    // Le filtre CSRF laisse passer ; l'authentification Bearer (JWT) reste responsable du contrôle d'accès.
    @Test
    void allowsBearerOnlyRequestOnCookieEndpointWithoutCsrfInProd() throws Exception {
        AuthProperties.Cookie cookieProps = new AuthProperties.Cookie("refresh_token", true, "Strict", "/api/v1/auth");
        AuthProperties props = new AuthProperties(null, cookieProps, null, new AuthProperties.Cors(List.of("https://app.example")), null);
        Environment env = mock(Environment.class);
        when(env.acceptsProfiles(Profiles.of("local", "test"))).thenReturn(false);
        when(env.acceptsProfiles(Profiles.of("test"))).thenReturn(false);
        CsrfOriginFilter filter = new CsrfOriginFilter(props, env, objectMapper);

        // Requête avec Bearer (via Authorization header simulée) mais aucun cookie refresh_token / csrf_token.
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        req.addHeader("Origin", "https://app.example");
        req.addHeader("Authorization", "Bearer eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.fake");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertEquals(200, res.getStatus());
        assertEquals(req, chain.getRequest());
    }
}