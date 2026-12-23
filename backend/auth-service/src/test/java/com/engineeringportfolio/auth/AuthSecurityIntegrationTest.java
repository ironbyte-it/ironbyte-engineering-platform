package com.engineeringportfolio.auth;

import com.engineeringportfolio.auth.entity.Role;
import com.engineeringportfolio.auth.entity.User;
import com.engineeringportfolio.auth.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private Long regularUserId;
    private String adminToken;
    private String userToken;

    @BeforeEach
    void setUp() throws Exception {
        userRepository.deleteAll();

        User admin = new User();
        admin.setUsername("Platform Admin");
        admin.setEmail("admin@ironbyte.test");
        admin.setPasswordHash(passwordEncoder.encode("AdminStrong!2026"));
        admin.setRole(Role.ADMIN);
        admin.setEnabled(true);
        userRepository.save(admin);

        User regular = new User();
        regular.setUsername("Regular Visitor");
        regular.setEmail("visitor@ironbyte.test");
        regular.setPasswordHash(passwordEncoder.encode("UserStrong!2026"));
        regular.setRole(Role.USER);
        regular.setEnabled(true);
        regularUserId = userRepository.save(regular).getId();

        adminToken = loginAndExtractToken("admin@ironbyte.test", "AdminStrong!2026");
        userToken = loginAndExtractToken("visitor@ironbyte.test", "UserStrong!2026");
    }

    @Test
    void validLoginIssuesJwtAndInvalidCredentialsReturnGeneric401() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"visitor@ironbyte.test\",\"password\":\"UserStrong!2026\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("user"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"visitor@ironbyte.test\",\"password\":\"WrongPassword\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"unknown@ironbyte.test\",\"password\":\"AnyPassword\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void refreshRotatesTokenAndBlocksReuseAfterRotationOrLogout() throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"visitor@ironbyte.test\",\"password\":\"UserStrong!2026\"}"))
                .andExpect(status().isOk())
                .andReturn();

        Cookie initialCookie = loginResult.getResponse().getCookie("refresh_token");
        Cookie initialCsrf = loginResult.getResponse().getCookie("csrf_token");
        assertThat(initialCookie).isNotNull();
        assertThat(initialCsrf).isNotNull();

        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(initialCookie, initialCsrf)
                        .header("X-CSRF-Token", initialCsrf.getValue()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();

        Cookie rotatedCookie = refreshResult.getResponse().getCookie("refresh_token");
        Cookie rotatedCsrf = refreshResult.getResponse().getCookie("csrf_token");
        assertThat(rotatedCookie).isNotNull();
        assertThat(rotatedCsrf).isNotNull();
        assertThat(rotatedCookie.getValue()).isNotEqualTo(initialCookie.getValue());

        String rotatedAccess = objectMapper.readTree(refreshResult.getResponse().getContentAsString())
                .get("accessToken").asText();

        // Reusing old refresh token must fail and revoke the token family
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(initialCookie, initialCsrf)
                        .header("X-CSRF-Token", initialCsrf.getValue()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(rotatedCookie, rotatedCsrf)
                        .header("X-CSRF-Token", rotatedCsrf.getValue()))
                .andExpect(status().isUnauthorized());

        // Logout revokes access token in TokenRevocationService
        mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(rotatedCookie, rotatedCsrf)
                        .header("X-CSRF-Token", rotatedCsrf.getValue())
                        .header("Authorization", "Bearer " + rotatedAccess))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + rotatedAccess))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ordinaryUserCannotAccessAdminEndpointsAndUnauthenticatedGets401() throws Exception {
        mockMvc.perform(get("/api/v1/auth/admin/users"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/auth/admin/users")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mockMvc.perform(patch("/api/v1/auth/admin/users/" + regularUserId + "/role")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"admin\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminUserCanListAndManageUsers() throws Exception {
        mockMvc.perform(get("/api/v1/auth/admin/users")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(patch("/api/v1/auth/admin/users/" + regularUserId + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk());

        // Disabled user can no longer authenticate
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"visitor@ironbyte.test\",\"password\":\"UserStrong!2026\"}"))
                .andExpect(status().isUnauthorized());
    }

    private String loginAndExtractToken(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return json.get("accessToken").asText();
    }
}