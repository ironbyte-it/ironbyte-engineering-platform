package com.engineeringportfolio.auth.controller;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.dto.AuthResponse;
import com.engineeringportfolio.auth.dto.UserDto;
import com.engineeringportfolio.auth.exception.GlobalExceptionHandler;
import com.engineeringportfolio.auth.security.JwtKeyProvider;
import com.engineeringportfolio.auth.service.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock
    private AuthService authService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        AuthProperties props = new AuthProperties(
                new AuthProperties.Jwt("https://api.test", "engineering-portfolio-api", "kid-1", 900, 604800,
                        null, null, null, null, true, List.of()),
                new AuthProperties.Cookie("refresh_token", false, "Strict", "/api/v1/auth"),
                new AuthProperties.Kafka(false, "auth.user.registered.v1"),
                new AuthProperties.Cors(List.of("http://localhost:4200")),
                new AuthProperties.BootstrapAdmin(false, "Admin", "", "")
        );
        JwtKeyProvider keyProvider = new JwtKeyProvider(props);
        AuthController controller = new AuthController(authService, keyProvider, props, new ObjectMapper());
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void loginSetsHttpOnlyCookieAndReturnsAuthResponse() throws Exception {
        UserDto user = new UserDto(1L, "Othmane Admin", "admin@portfolio.com", "admin", null);
        AuthResponse response = AuthResponse.of(user, "jwt.token.value", 900);
        when(authService.login(any())).thenReturn(new AuthService.AuthSessionResult(response, "opaque-refresh"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@portfolio.com\",\"password\":\"Admin@123\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("refresh_token=opaque-refresh")))
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("HttpOnly")))
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("SameSite=Strict")))
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("Path=/api/v1/auth")))
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("jwt.token.value"))))
                .andExpect(jsonPath("$.user.role").value("admin"))
                .andExpect(jsonPath("$.accessToken").value("jwt.token.value"))
                .andExpect(jsonPath("$.token").value("jwt.token.value"));
    }

    @Test
    void registerReturnsRfc7807OnInvalidInput() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"A\",\"email\":\"not-an-email\",\"password\":\"123\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details").isArray());
    }

    @Test
    void jwksEndpointReturnsPublicRsaKey() throws Exception {
        mockMvc.perform(get("/api/v1/auth/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].alg").value("RS256"));
    }

    @Test
    void refreshWorksFromHttpOnlyCookieWithoutJsonContentType() throws Exception {
        UserDto user = new UserDto(1L, "Othmane Admin", "admin@portfolio.com", "admin", null);
        AuthResponse response = AuthResponse.of(user, "new.jwt.token", 900);
        when(authService.refresh("old-refresh")).thenReturn(new AuthService.AuthSessionResult(response, "new-refresh"));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie("refresh_token", "old-refresh")))
                .andExpect(status().isOk())
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("refresh_token=new-refresh")))
                .andExpect(jsonPath("$.accessToken").value("new.jwt.token"));
    }
}
