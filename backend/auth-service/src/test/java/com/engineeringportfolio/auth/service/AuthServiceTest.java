package com.engineeringportfolio.auth.service;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.config.RateLimitProperties;
import com.engineeringportfolio.auth.dto.LoginRequest;
import com.engineeringportfolio.auth.dto.RegisterRequest;
import com.engineeringportfolio.auth.dto.UserDto;
import com.engineeringportfolio.auth.entity.RefreshToken;
import com.engineeringportfolio.auth.entity.Role;
import com.engineeringportfolio.auth.entity.User;
import com.engineeringportfolio.auth.event.AuthEventPublisher;
import com.engineeringportfolio.auth.exception.EmailAlreadyExistsException;
import com.engineeringportfolio.auth.exception.InvalidCredentialsException;
import com.engineeringportfolio.auth.exception.InvalidTokenException;
import com.engineeringportfolio.auth.exception.TooManyRequestsException;
import com.engineeringportfolio.auth.repository.RefreshTokenRepository;
import com.engineeringportfolio.auth.repository.UserRepository;
import com.engineeringportfolio.auth.security.JwtKeyProvider;
import com.engineeringportfolio.auth.security.JwtService;
import com.engineeringportfolio.auth.security.RateLimitService;
import com.engineeringportfolio.auth.security.RateLimitStoreUnavailableException;
import com.engineeringportfolio.auth.security.TokenRevocationService;
import com.engineeringportfolio.auth.util.TokenHashUtils;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private TokenRevocationService tokenRevocationService;
    @Mock
    private AuthEventPublisher eventPublisher;
    @Mock
    private RateLimitService rateLimitService;
    @Mock
    private AuthMetricsService metrics;
    @Mock
    private UserCacheService userCacheService;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private AuthProperties props;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        props = new AuthProperties(
                new AuthProperties.Jwt("https://api.test", "engineering-portfolio-api", "kid-1", 900, 604800,
                        null, null, null, null, true, List.of()),
                new AuthProperties.Cookie("refresh_token", false, "Strict", "/api/v1/auth"),
                new AuthProperties.Kafka(false, "auth.user.registered.v1"),
                new AuthProperties.Cors(List.of("http://localhost:4200")),
                new AuthProperties.BootstrapAdmin(false, "Admin", "", "")
        );
        passwordEncoder = new BCryptPasswordEncoder(4);
        jwtService = new JwtService(new JwtKeyProvider(props), props);

        lenient().when(rateLimitService.tryConsume(anyString(), anyInt(), any(Duration.class))).thenReturn(true);

        authService = newService(passwordEncoder, rateLimitProperties(10));
    }

    private RateLimitProperties rateLimitProperties(int loginAccountPer15Minutes) {
        return new RateLimitProperties(20, loginAccountPer15Minutes, 10, 30, false, List.of("127.0.0.1"));
    }

    private AuthService newService(PasswordEncoder encoder, RateLimitProperties rateLimit) {
        return new AuthService(
                userRepository,
                refreshTokenRepository,
                encoder,
                jwtService,
                tokenRevocationService,
                eventPublisher,
                props,
                rateLimit,
                rateLimitService,
                metrics,
                userCacheService
        );
    }

    private User user(Long id, String email, String rawPassword, boolean enabled) {
        User user = new User();
        user.setId(id);
        user.setEmail(email);
        user.setUsername("User" + id);
        user.setRole(Role.USER);
        user.setEnabled(enabled);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        return user;
    }

    @Test
    void registerCreatesUserPublishesEventAndIssuesTokens() {
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(10L);
            return u;
        });
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> inv.getArgument(0));

        AuthService.AuthSessionResult result = authService.register(
                new RegisterRequest("Alice", "  Alice@Example.com ", "StrongPass123!")
        );

        assertThat(result.response().user().id()).isEqualTo(10L);
        assertThat(result.response().user().email()).isEqualTo("alice@example.com");
        assertThat(result.response().user().role()).isEqualTo("user");
        assertThat(result.response().accessToken()).isNotBlank();
        assertThat(result.rawRefreshToken()).isNotBlank();
        verify(eventPublisher).publishUserRegistered(any(User.class));
    }

    @Test
    void registerRejectsDuplicateEmail() {
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("Alice", "alice@example.com", "StrongPass123!")
        )).isInstanceOf(EmailAlreadyExistsException.class);
    }

    @Test
    void registerRejectsCaseInsensitiveDuplicateUsingNormalizedExactLookup() {
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("Alice", "ALICE@Example.COM", "StrongPass123!")
        )).isInstanceOf(EmailAlreadyExistsException.class);

        verify(userRepository).existsByEmail("alice@example.com");
    }

    @Test
    void loginRejectsWrongPasswordAndUsesNormalizedExactLookup() {
        User user = user(1L, "bob@example.com", "CorrectPass123!", true);
        when(userRepository.findByEmail("bob@example.com")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.login(new LoginRequest(" BOB@Example.com ", "WrongPass!")))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void loginAcceptsValidCredentialsWithMixedCaseEmail() {
        User user = user(2L, "carol@example.com", "CorrectPass123!", true);
        when(userRepository.findByEmail("carol@example.com")).thenReturn(Optional.of(user));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> inv.getArgument(0));

        AuthService.AuthSessionResult result = authService.login(
                new LoginRequest("Carol@Example.COM", "CorrectPass123!"));

        assertThat(result.response().accessToken()).isNotBlank();
        assertThat(result.rawRefreshToken()).isNotBlank();
    }

    @Test
    void loginThrowsTooManyRequestsWhenAccountRateLimitExceeded() {
        when(rateLimitService.tryConsume(anyString(), anyInt(), any(Duration.class))).thenReturn(false);
        AuthService serviceWithLimit = newService(passwordEncoder, rateLimitProperties(7));

        assertThatThrownBy(() -> serviceWithLimit.login(new LoginRequest("limited@example.com", "AnyPass123!")))
                .isInstanceOf(TooManyRequestsException.class);

        String expectedKey = "auth:rl:login:account:" + TokenHashUtils.sha256Hex("limited@example.com");
        verify(rateLimitService).tryConsume(eq(expectedKey), eq(7), eq(Duration.ofMinutes(15)));
    }

    @Test
    void loginPropagatesRateLimitStoreUnavailableFailClosed() {
        when(rateLimitService.tryConsume(anyString(), anyInt(), any(Duration.class)))
                .thenThrow(new RateLimitStoreUnavailableException("Redis down"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("bob@example.com", "AnyPass123!")))
                .isInstanceOf(RateLimitStoreUnavailableException.class);
        verify(userRepository, org.mockito.Mockito.never()).findByEmail(anyString());
    }

    @Test
    void unknownUserLoginStillRunsDummyBcryptAndReturnsGenericError() {
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("dummy-hash");
        when(encoder.matches("SomePass123!", "dummy-hash")).thenReturn(false);
        AuthService service = newService(encoder, rateLimitProperties(10));
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login(new LoginRequest("nobody@example.com", "SomePass123!")))
                .isInstanceOf(InvalidCredentialsException.class);

        verify(encoder).matches("SomePass123!", "dummy-hash");
    }

    @Test
    void disabledUserLoginStillRunsBcryptAndReturnsGenericError() {
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("dummy-hash");
        when(encoder.matches("SomePass123!", "stored-hash")).thenReturn(true);
        AuthService service = newService(encoder, rateLimitProperties(10));
        User disabled = user(9L, "disabled@example.com", "SomePass123!", false);
        disabled.setPasswordHash("stored-hash");
        when(userRepository.findByEmail("disabled@example.com")).thenReturn(Optional.of(disabled));

        assertThatThrownBy(() -> service.login(new LoginRequest("disabled@example.com", "SomePass123!")))
                .isInstanceOf(InvalidCredentialsException.class);

        verify(encoder).matches("SomePass123!", "stored-hash");
    }

    @Test
    void refreshRotatesTokenAndMarksOldTokenReplaced() {
        User user = user(5L, "eve@example.com", "SomePass123!", true);
        String raw = "valid-raw-token";
        RefreshToken existing = new RefreshToken();
        existing.setTokenHash(TokenHashUtils.sha256Hex(raw));
        existing.setFamilyId("family-1");
        existing.setUser(user);
        existing.setRevoked(false);
        existing.setExpiresAt(Instant.now().plusSeconds(3600));
        when(refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256Hex(raw)))
                .thenReturn(Optional.of(existing));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> inv.getArgument(0));

        AuthService.AuthSessionResult rotated = authService.refresh(raw);

        assertThat(rotated.rawRefreshToken()).isNotBlank().isNotEqualTo(raw);
        assertThat(existing.isRevoked()).isTrue();
        assertThat(existing.getReplacedByHash()).isEqualTo(TokenHashUtils.sha256Hex(rotated.rawRefreshToken()));
        verify(refreshTokenRepository).save(existing);
    }

    @Test
    void refreshDetectsTokenReuseAndRevokesFamily() {
        User user = user(5L, "eve@example.com", "SomePass123!", true);

        String raw = "reused-raw-token";
        RefreshToken reused = new RefreshToken();
        reused.setTokenHash(TokenHashUtils.sha256Hex(raw));
        reused.setFamilyId("family-xyz");
        reused.setUser(user);
        reused.setRevoked(true);
        reused.setExpiresAt(Instant.now().plusSeconds(3600));

        when(refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256Hex(raw)))
                .thenReturn(Optional.of(reused));

        assertThatThrownBy(() -> authService.refresh(raw))
                .isInstanceOf(InvalidTokenException.class);

        verify(refreshTokenRepository).revokeFamily("family-xyz");
    }

    @Test
    void refreshRejectsAndRevokesExpiredToken() {
        User user = user(5L, "eve@example.com", "SomePass123!", true);
        String raw = "expired-raw-token";
        RefreshToken expired = new RefreshToken();
        expired.setTokenHash(TokenHashUtils.sha256Hex(raw));
        expired.setFamilyId("family-exp");
        expired.setUser(user);
        expired.setRevoked(false);
        expired.setExpiresAt(Instant.now().minusSeconds(1));
        when(refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256Hex(raw)))
                .thenReturn(Optional.of(expired));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThatThrownBy(() -> authService.refresh(raw))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("expired");
        assertThat(expired.isRevoked()).isTrue();
        verify(refreshTokenRepository).save(expired);
    }

    @Test
    void refreshRejectsDisabledUser() {
        User disabled = user(6L, "disabled@example.com", "SomePass123!", false);
        String raw = "disabled-user-token";
        RefreshToken token = new RefreshToken();
        token.setTokenHash(TokenHashUtils.sha256Hex(raw));
        token.setFamilyId("family-disabled");
        token.setUser(disabled);
        token.setRevoked(false);
        token.setExpiresAt(Instant.now().plusSeconds(3600));
        when(refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256Hex(raw)))
                .thenReturn(Optional.of(token));

        assertThatThrownBy(() -> authService.refresh(raw))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("disabled");
    }

    @Test
    void logoutRevokesRefreshTokenAndAccessToken() {
        User user = user(7L, "frank@example.com", "SomePass123!", true);
        String rawRefresh = "logout-refresh-token";
        RefreshToken token = new RefreshToken();
        token.setTokenHash(TokenHashUtils.sha256Hex(rawRefresh));
        token.setUser(user);
        token.setRevoked(false);
        token.setExpiresAt(Instant.now().plusSeconds(3600));
        when(refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256Hex(rawRefresh)))
                .thenReturn(Optional.of(token));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> inv.getArgument(0));
        String accessToken = jwtService.generateAccessToken(user);

        authService.logout(rawRefresh, accessToken);

        assertThat(token.isRevoked()).isTrue();
        verify(tokenRevocationService).revokeAccessToken(anyString(), any(Duration.class));
    }

    @Test
    void roleChangeAndDisablementRevokeRefreshTokensAndEvictCache() {
        User user = user(8L, "grace@example.com", "SomePass123!", true);
        when(userRepository.findById(8L)).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserDto promoted = authService.updateUserRole(8L, Role.ADMIN);
        assertThat(promoted.role()).isEqualTo("admin");
        verify(refreshTokenRepository).revokeAllForUser(8L);
        verify(userCacheService).evictUser(8L);

        UserDto disabled = authService.updateUserStatus(8L, false);
        assertThat(disabled.id()).isEqualTo(8L);
        verify(refreshTokenRepository, org.mockito.Mockito.times(2)).revokeAllForUser(8L);
        verify(userCacheService, org.mockito.Mockito.times(2)).evictUser(8L);
    }

    @Test
    void getCurrentUserUsesCachedUserStateWithoutRepositoryLookup() {
        when(userCacheService.getUserState(12L)).thenReturn(new UserCacheService.CachedUserState(
                12L, "Cached User", "cached@example.com", true, Role.USER, "https://cdn.example/avatar.png"));

        UserDto dto = authService.getCurrentUser(12L);

        assertThat(dto.id()).isEqualTo(12L);
        assertThat(dto.username()).isEqualTo("Cached User");
        assertThat(dto.email()).isEqualTo("cached@example.com");
        assertThat(dto.role()).isEqualTo("user");
        assertThat(dto.avatarUrl()).isEqualTo("https://cdn.example/avatar.png");
        verify(userRepository, org.mockito.Mockito.never()).findById(12L);
    }
}
