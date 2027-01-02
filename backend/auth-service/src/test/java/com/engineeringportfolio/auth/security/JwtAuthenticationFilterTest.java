package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.entity.User;
import com.engineeringportfolio.auth.repository.UserRepository;
import com.engineeringportfolio.auth.service.AuthMetricsService;
import com.engineeringportfolio.auth.service.UserCacheService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.micrometer.core.instrument.Timer;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {

    @Test
    @SuppressWarnings("unchecked")
    void revocationStoreUnavailableResponseIsValidJsonForQuotedAndBackslashPaths() throws Exception {
        JwtService jwtService = mock(JwtService.class);
        TokenRevocationService revocationService = mock(TokenRevocationService.class);
        UserCacheService userCacheService = mock(UserCacheService.class);
        ObjectProvider<UserRepository> userRepositoryProvider = mock(ObjectProvider.class);
        AuthMetricsService metrics = mock(AuthMetricsService.class);
        ObjectMapper objectMapper = new ObjectMapper();
        when(metrics.startJwtValidation()).thenReturn(mock(Timer.Sample.class));
        when(jwtService.parseAndValidate(anyString())).thenReturn(
                Jwts.claims().id("jti-1").subject("1").build());
        when(revocationService.isAccessTokenRevoked("jti-1"))
                .thenThrow(new RevocationStoreUnavailableException("redis down"));

        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(
                jwtService, revocationService, userCacheService, userRepositoryProvider, metrics, objectMapper);

        String hostilePath = "/api/v1/portfolio/\"quoted\"\\path\nnewline";
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/portfolio/profile");
        request.setRequestURI(hostilePath);
        request.addHeader("Authorization", "Bearer token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> { };

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        JsonNode body = objectMapper.readTree(response.getContentAsString());
        assertThat(body.path("status").asInt()).isEqualTo(503);
        assertThat(body.path("code").asText()).isEqualTo("REVOCATION_STORE_UNAVAILABLE");
        assertThat(body.path("path").asText()).isEqualTo(hostilePath);
    }
}
