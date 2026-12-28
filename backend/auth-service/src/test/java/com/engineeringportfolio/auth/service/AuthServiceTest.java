package com.engineeringportfolio.auth.service;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.dto.LoginRequest;
import com.engineeringportfolio.auth.dto.RegisterRequest;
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
import com.engineeringportfolio.auth.security.TokenRevocationService;
import com.engineeringportfolio.auth.util.TokenHashUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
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
    private ObjectProvider<RateLimitService> rateLimitServiceProvider;
    @Mock
    private Environment environment;
    @Mock
    private AuthMetricsService metrics;
    @Mock
    private UserCacheService userCacheService;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        AuthProperties props = new AuthProperties(
                new AuthProperties.Jwt("https://api.test", "kid-1", 900, 604800, null, null, null, null, true),
                new AuthProperties.Cookie("refresh_token", false, "Strict", "/api/v1/auth"),
                new AuthProperties.Kafka(false, "auth.user.registered.v1"),
                new AuthProperties.Cors(List.of("http://localhost:4200")),
                new AuthProperties.BootstrapAdmin(false, "Admin", "", "")
        );
        passwordEncoder = new BCryptPasswordEncoder(4);
        jwtService = new JwtService(new JwtKeyProvider(props), props);

        lenient().when(rateLimitServiceProvider.getIfAvailable()).thenReturn(rateLimitService);
        lenient().when(rateLimitService.tryConsume(anyString(), anyInt(), any(Duration.class))).thenReturn(true);
        lenient().when(environment.getProperty(eq("app.rate-limit.login-account-per-15-minutes"), eq("10")))
                .thenReturn("10");

        authService = new AuthService(
                userRepository,
                refreshTokenRepository,
                passwordEncoder,
                jwtService,
                tokenRevocationService,
                eventPublisher,
                props,
                rateLimitServiceProvider,
                environment,
                metrics,
                userCacheService
        );
    }

    @Test
    void registerCreatesUserPublishesEventAndIssuesTokens() {
        when(userRepository.existsByEmailIgnoreCase("alice@example.com")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(10L);
            return u;
        });
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> inv.getArgument(0));

        AuthService.AuthSessionResult result = authService.register(
                new RegisterRequest("Alice", "Alice@Example.com", "StrongPass123!")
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
        when(userRepository.existsByEmailIgnoreCase("alice@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("Alice", "alice@example.com", "StrongPass123!")
        )).isInstanceOf(EmailAlreadyExistsException.class);
    }

    @Test
    void loginRejectsWrongPassword() {
        User user = new User();
        user.setId(1L);
        user.setEmail("bob@example.com");
        user.setUsername("Bob");
        user.setRole(Role.USER);
        user.setPasswordHash(passwordEncoder.encode("CorrectPass123!"));
        when(userRepository.findByEmailIgnoreCase("bob@example.com")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.login(new LoginRequest("bob@example.com", "WrongPass!")))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void loginThrowsTooManyRequestsWhenAccountRateLimitExceeded() {
        when(rateLimitService.tryConsume(anyString(), anyInt(), any(Duration.class))).thenReturn(false);

        assertThatThrownBy(() -> authService.login(new LoginRequest("limited@example.com", "AnyPass123!")))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void refreshDetectsTokenReuseAndRevokesFamily() {
        User user = new User();
        user.setId(5L);
        user.setEmail("eve@example.com");
        user.setUsername("Eve");
        user.setRole(Role.USER);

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
}