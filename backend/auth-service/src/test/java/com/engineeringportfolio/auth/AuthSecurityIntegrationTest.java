package com.engineeringportfolio.auth;

import com.engineeringportfolio.auth.entity.RefreshToken;
import com.engineeringportfolio.auth.entity.Role;
import com.engineeringportfolio.auth.entity.User;
import com.engineeringportfolio.auth.repository.RefreshTokenRepository;
import com.engineeringportfolio.auth.repository.UserRepository;
import com.engineeringportfolio.auth.service.RefreshTokenCleanupService;
import com.engineeringportfolio.auth.util.TokenHashUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthSecurityIntegrationTest {

    private static final AtomicInteger CLIENT_IP_SEQUENCE = new AtomicInteger(1);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private RefreshTokenCleanupService refreshTokenCleanupService;

    private Long regularUserId;
    private String adminToken;
    private String userToken;
    private String adminEmail;
    private String visitorEmail;
    private String visitorPassword;
    private String clientIp;

    @BeforeEach
    void setUp() throws Exception {
        userRepository.deleteAll();

        String runId = UUID.randomUUID().toString().substring(0, 8);
        adminEmail = "admin-" + runId + "@ironbyte.test";
        visitorEmail = "visitor-" + runId + "@ironbyte.test";
        visitorPassword = "UserStrong!2026";
        clientIp = "10.77." + (CLIENT_IP_SEQUENCE.getAndIncrement() % 200) + ".10";

        User admin = new User();
        admin.setUsername("Platform Admin");
        admin.setEmail(adminEmail);
        admin.setPasswordHash(passwordEncoder.encode("AdminStrong!2026"));
        admin.setRole(Role.ADMIN);
        admin.setEnabled(true);
        userRepository.save(admin);

        User regular = new User();
        regular.setUsername("Regular Visitor");
        regular.setEmail(visitorEmail);
        regular.setPasswordHash(passwordEncoder.encode(visitorPassword));
        regular.setRole(Role.USER);
        regular.setEnabled(true);
        regularUserId = userRepository.save(regular).getId();

        adminToken = loginAndExtractToken(adminEmail, "AdminStrong!2026");
        userToken = loginAndExtractToken(visitorEmail, visitorPassword);
    }

    private MockHttpServletRequestBuilder asClient(MockHttpServletRequestBuilder builder) {
        return builder.with(request -> {
            request.setRemoteAddr(clientIp);
            return request;
        });
    }

    private MvcResult loginWithCookies(String email, String password) throws Exception {
        return mockMvc.perform(asClient(post("/api/v1/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private String loginAndExtractToken(String email, String password) throws Exception {
        MvcResult result = loginWithCookies(email, password);
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return json.get("accessToken").asText();
    }

    private String loginBody(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    @Test
    void validLoginIssuesJwtAndInvalidCredentialsReturnGeneric401() throws Exception {
        mockMvc.perform(asClient(post("/api/v1/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(visitorEmail, visitorPassword)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("user"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty());

        String wrongPasswordBody = mockMvc.perform(asClient(post("/api/v1/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(visitorEmail, "WrongPassword")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andReturn().getResponse().getContentAsString();

        String unknownUserBody = mockMvc.perform(asClient(post("/api/v1/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("unknown-" + UUID.randomUUID() + "@ironbyte.test", "AnyPassword")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andReturn().getResponse().getContentAsString();

        JsonNode wrongPassword = objectMapper.readTree(wrongPasswordBody);
        JsonNode unknownUser = objectMapper.readTree(unknownUserBody);
        assertThat(wrongPassword.get("code")).isEqualTo(unknownUser.get("code"));
        assertThat(wrongPassword.get("message")).isEqualTo(unknownUser.get("message"));
        assertThat(wrongPassword.get("status").asInt()).isEqualTo(unknownUser.get("status").asInt());
    }

    @Test
    void duplicateEmailRegistrationIsRejectedCaseInsensitivelyAndLoginIsCaseInsensitive() throws Exception {
        String uniqueEmail = "new.user." + UUID.randomUUID().toString().substring(0, 8) + "@Example.com";
        String normalized = uniqueEmail.toLowerCase();

        mockMvc.perform(asClient(post("/api/v1/auth/register"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"New User\",\"email\":\"" + uniqueEmail + "\",\"password\":\"StrongPass123!\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.email").value(normalized));

        mockMvc.perform(asClient(post("/api/v1/auth/register"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"Other User\",\"email\":\"" + normalized + "\",\"password\":\"StrongPass123!\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));

        mockMvc.perform(asClient(post("/api/v1/auth/register"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"Other User 2\",\"email\":\"" + uniqueEmail.toUpperCase() + "\",\"password\":\"StrongPass123!\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));

        mockMvc.perform(asClient(post("/api/v1/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(normalized.toUpperCase(), "StrongPass123!")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(normalized));
    }

    @Test
    void loginCookiesAreHttpOnlyPathScopedAndCarryCsrfToken() throws Exception {
        MvcResult result = loginWithCookies(visitorEmail, visitorPassword);
        List<String> setCookies = result.getResponse().getHeaders("Set-Cookie");

        String refreshHeader = setCookies.stream()
                .filter(value -> value.startsWith("refresh_token=")).findFirst().orElseThrow();
        String csrfHeader = setCookies.stream()
                .filter(value -> value.startsWith("csrf_token=")).findFirst().orElseThrow();

        assertThat(refreshHeader).contains("HttpOnly");
        assertThat(refreshHeader).contains("SameSite=Lax");
        assertThat(refreshHeader).contains("Path=/api/v1/auth");
        assertThat(refreshHeader).doesNotContain("accessToken");
        assertThat(csrfHeader).doesNotContain("HttpOnly");
        assertThat(csrfHeader).contains("Path=/api/v1/auth");
        assertThat(result.getResponse().getCookie("refresh_token").isHttpOnly()).isTrue();
    }

    @Test
    void refreshRotatesTokenAndBlocksReuseAfterRotationOrLogout() throws Exception {
        MvcResult loginResult = loginWithCookies(visitorEmail, visitorPassword);

        Cookie initialCookie = loginResult.getResponse().getCookie("refresh_token");
        Cookie initialCsrf = loginResult.getResponse().getCookie("csrf_token");
        assertThat(initialCookie).isNotNull();
        assertThat(initialCsrf).isNotNull();

        MvcResult refreshResult = mockMvc.perform(asClient(post("/api/v1/auth/refresh"))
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
        mockMvc.perform(asClient(post("/api/v1/auth/refresh"))
                        .cookie(initialCookie, initialCsrf)
                        .header("X-CSRF-Token", initialCsrf.getValue()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(asClient(post("/api/v1/auth/refresh"))
                        .cookie(rotatedCookie, rotatedCsrf)
                        .header("X-CSRF-Token", rotatedCsrf.getValue()))
                .andExpect(status().isUnauthorized());

        // Logout revokes access token in TokenRevocationService and clears cookies
        MvcResult logoutResult = mockMvc.perform(asClient(post("/api/v1/auth/logout"))
                        .cookie(rotatedCookie, rotatedCsrf)
                        .header("X-CSRF-Token", rotatedCsrf.getValue())
                        .header("Authorization", "Bearer " + rotatedAccess))
                .andExpect(status().isNoContent())
                .andReturn();

        Cookie clearedRefresh = logoutResult.getResponse().getCookie("refresh_token");
        Cookie clearedCsrf = logoutResult.getResponse().getCookie("csrf_token");
        assertThat(clearedRefresh).isNotNull();
        assertThat(clearedRefresh.getValue()).isEmpty();
        assertThat(clearedRefresh.getMaxAge()).isZero();
        assertThat(clearedCsrf).isNotNull();
        assertThat(clearedCsrf.getMaxAge()).isZero();

        mockMvc.perform(asClient(get("/api/v1/auth/me"))
                        .header("Authorization", "Bearer " + rotatedAccess))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshRequiresValidCsrfTokenAndAllowedOrigin() throws Exception {
        MvcResult loginResult = loginWithCookies(visitorEmail, visitorPassword);
        Cookie refreshCookie = loginResult.getResponse().getCookie("refresh_token");
        Cookie csrfCookie = loginResult.getResponse().getCookie("csrf_token");

        mockMvc.perform(asClient(post("/api/v1/auth/refresh"))
                        .cookie(refreshCookie, csrfCookie)
                        .header("Origin", "http://localhost:4200"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_TOKEN_INVALID"));

        // Disallowed origins are rejected by the CORS layer before the CSRF filter is reached.
        mockMvc.perform(asClient(post("/api/v1/auth/refresh"))
                        .cookie(refreshCookie, csrfCookie)
                        .header("Origin", "https://evil.example")
                        .header("X-CSRF-Token", csrfCookie.getValue()))
                .andExpect(status().isForbidden());

        mockMvc.perform(asClient(post("/api/v1/auth/refresh"))
                        .cookie(refreshCookie, csrfCookie)
                        .header("Origin", "http://localhost:4200")
                        .header("X-CSRF-Token", "wrong-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_TOKEN_INVALID"));

        mockMvc.perform(asClient(post("/api/v1/auth/refresh"))
                        .cookie(refreshCookie, csrfCookie)
                        .header("Origin", "http://localhost:4200")
                        .header("X-CSRF-Token", csrfCookie.getValue()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    void expiredRefreshTokenIsRejectedAndMarkedRevoked() throws Exception {
        MvcResult loginResult = loginWithCookies(visitorEmail, visitorPassword);
        Cookie refreshCookie = loginResult.getResponse().getCookie("refresh_token");
        Cookie csrfCookie = loginResult.getResponse().getCookie("csrf_token");
        String tokenHash = TokenHashUtils.sha256Hex(refreshCookie.getValue());

        jdbcTemplate.update(
                "UPDATE refresh_tokens SET expires_at = ? WHERE token_hash = ?",
                Timestamp.from(Instant.now().minusSeconds(60)),
                tokenHash
        );

        mockMvc.perform(asClient(post("/api/v1/auth/refresh"))
                        .cookie(refreshCookie, csrfCookie)
                        .header("X-CSRF-Token", csrfCookie.getValue()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));

        Boolean revoked = jdbcTemplate.queryForObject(
                "SELECT revoked FROM refresh_tokens WHERE token_hash = ?", Boolean.class, tokenHash);
        assertThat(revoked).isTrue();
    }

    @Test
    void disablingAccountRevokesRefreshTokensAndBlocksLoginAndAccessToken() throws Exception {
        MvcResult loginResult = loginWithCookies(visitorEmail, visitorPassword);
        Cookie refreshCookie = loginResult.getResponse().getCookie("refresh_token");
        Cookie csrfCookie = loginResult.getResponse().getCookie("csrf_token");

        mockMvc.perform(asClient(patch("/api/v1/auth/admin/users/" + regularUserId + "/status"))
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk());

        mockMvc.perform(asClient(post("/api/v1/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(visitorEmail, visitorPassword)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        mockMvc.perform(asClient(post("/api/v1/auth/refresh"))
                        .cookie(refreshCookie, csrfCookie)
                        .header("X-CSRF-Token", csrfCookie.getValue()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(asClient(get("/api/v1/auth/me"))
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void roleChangeRevokesRefreshTokensAndInvalidatesOldAccessToken() throws Exception {
        MvcResult loginResult = loginWithCookies(visitorEmail, visitorPassword);
        Cookie refreshCookie = loginResult.getResponse().getCookie("refresh_token");
        Cookie csrfCookie = loginResult.getResponse().getCookie("csrf_token");

        mockMvc.perform(asClient(patch("/api/v1/auth/admin/users/" + regularUserId + "/role"))
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"admin\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("admin"));

        mockMvc.perform(asClient(post("/api/v1/auth/refresh"))
                        .cookie(refreshCookie, csrfCookie)
                        .header("X-CSRF-Token", csrfCookie.getValue()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(asClient(get("/api/v1/auth/me"))
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void accountLoginRateLimitReturns429AfterConfiguredAttempts() throws Exception {
        String email = "limit-" + UUID.randomUUID().toString().substring(0, 8) + "@ironbyte.test";
        for (int attempt = 0; attempt < 10; attempt++) {
            mockMvc.perform(asClient(post("/api/v1/auth/login"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginBody(email, "WrongPass123!")))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(asClient(post("/api/v1/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(email, "WrongPass123!")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "900"))
                .andExpect(jsonPath("$.code").value("RATE_LIMIT_EXCEEDED"));
    }

    @Test
    void ipLoginRateLimitReturns429AcrossDifferentAccounts() throws Exception {
        String rateLimitIp = "10.99.99.99";
        for (int attempt = 0; attempt < 20; attempt++) {
            String email = "ip-" + UUID.randomUUID().toString().substring(0, 8) + "@ironbyte.test";
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(request -> {
                                request.setRemoteAddr(rateLimitIp);
                                return request;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginBody(email, "WrongPass123!")))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .with(request -> {
                            request.setRemoteAddr(rateLimitIp);
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("ip-last-" + UUID.randomUUID().toString().substring(0, 8) + "@ironbyte.test", "WrongPass123!")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.code").value("RATE_LIMIT_EXCEEDED"));
    }

    @Test
    void ordinaryUserCannotAccessAdminEndpointsAndUnauthenticatedGets401() throws Exception {
        mockMvc.perform(asClient(get("/api/v1/auth/admin/users")))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(asClient(get("/api/v1/auth/admin/users"))
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mockMvc.perform(asClient(patch("/api/v1/auth/admin/users/" + regularUserId + "/role"))
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"admin\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminUserCanListAndManageUsers() throws Exception {
        mockMvc.perform(asClient(get("/api/v1/auth/admin/users"))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(asClient(patch("/api/v1/auth/admin/users/" + regularUserId + "/status"))
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk());

        // Disabled user can no longer authenticate
        mockMvc.perform(asClient(post("/api/v1/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(visitorEmail, visitorPassword)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshTokenCleanupDeletesExpiredRowsAndKeepsActiveOnes() {
        User user = userRepository.findById(regularUserId).orElseThrow();

        RefreshToken expired = new RefreshToken();
        expired.setTokenHash(UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", ""));
        expired.setFamilyId("cleanup-family-expired");
        expired.setUser(user);
        expired.setExpiresAt(Instant.now().minusSeconds(60));
        expired.setRevoked(false);
        expired = refreshTokenRepository.save(expired);

        RefreshToken active = new RefreshToken();
        active.setTokenHash(UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", ""));
        active.setFamilyId("cleanup-family-active");
        active.setUser(user);
        active.setExpiresAt(Instant.now().plusSeconds(3600));
        active.setRevoked(false);
        active = refreshTokenRepository.save(active);

        refreshTokenCleanupService.cleanupExpiredTokens();

        assertThat(refreshTokenRepository.findById(expired.getId())).isEmpty();
        assertThat(refreshTokenRepository.findById(active.getId())).isPresent();
    }

    @Test
    void bearerOnlyAuthenticationWorksWithoutCsrfOrCookies() throws Exception {
        // A Bearer-only caller (no cookies, no CSRF material) can access protected endpoints.
        // This preserves stateless JWT / Bearer API compatibility: CSRF only applies to
        // cookie-authenticated endpoints (refresh / logout).
        mockMvc.perform(asClient(get("/api/v1/auth/me"))
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(visitorEmail));
    }

    @Test
    void refreshAndLogoutRequireCsrfWhenCookieAuthenticated() throws Exception {
        // A state-changing cookie endpoint with a refresh cookie but no CSRF token is rejected,
        // while the same request with matching CSRF token succeeds.
        MvcResult loginResult = loginWithCookies(visitorEmail, visitorPassword);
        Cookie refreshCookie = loginResult.getResponse().getCookie("refresh_token");
        Cookie csrfCookie = loginResult.getResponse().getCookie("csrf_token");
        assertThat(refreshCookie).isNotNull();
        assertThat(csrfCookie).isNotNull();

        // Missing CSRF header -> 403
        mockMvc.perform(asClient(post("/api/v1/auth/refresh"))
                        .cookie(refreshCookie, csrfCookie)
                        .header("Origin", "http://localhost:4200"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_TOKEN_INVALID"));

        // Matching CSRF header -> 200 (rotation issues new cookies)
        MvcResult refreshResult = mockMvc.perform(asClient(post("/api/v1/auth/refresh"))
                        .cookie(refreshCookie, csrfCookie)
                        .header("Origin", "http://localhost:4200")
                        .header("X-CSRF-Token", csrfCookie.getValue()))
                .andExpect(status().isOk())
                .andReturn();
        Cookie rotatedRefresh = refreshResult.getResponse().getCookie("refresh_token");
        Cookie rotatedCsrf = refreshResult.getResponse().getCookie("csrf_token");
        assertThat(rotatedRefresh).isNotNull();
        assertThat(rotatedCsrf).isNotNull();

        // Logout without CSRF -> 403
        mockMvc.perform(asClient(post("/api/v1/auth/logout"))
                        .cookie(rotatedRefresh, rotatedCsrf)
                        .header("Origin", "http://localhost:4200"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_TOKEN_INVALID"));

        // Logout with matching CSRF + Bearer -> 204
        mockMvc.perform(asClient(post("/api/v1/auth/logout"))
                        .cookie(rotatedRefresh, rotatedCsrf)
                        .header("Origin", "http://localhost:4200")
                        .header("X-CSRF-Token", rotatedCsrf.getValue())
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isNoContent());
    }
}
