package com.engineeringportfolio.auth.service;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.dto.AuthResponse;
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
import com.engineeringportfolio.auth.exception.ResourceNotFoundException;
import com.engineeringportfolio.auth.exception.TooManyRequestsException;
import com.engineeringportfolio.auth.repository.RefreshTokenRepository;
import com.engineeringportfolio.auth.repository.UserRepository;
import com.engineeringportfolio.auth.security.JwtService;
import com.engineeringportfolio.auth.security.RateLimitService;
import com.engineeringportfolio.auth.security.RateLimitStoreUnavailableException;
import com.engineeringportfolio.auth.security.TokenRevocationService;
import com.engineeringportfolio.auth.util.TokenHashUtils;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    public record AuthSessionResult(AuthResponse response, String rawRefreshToken) {}

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TokenRevocationService tokenRevocationService;
    private final AuthEventPublisher eventPublisher;
    private final AuthProperties properties;
    private final ObjectProvider<RateLimitService> rateLimitServiceProvider;
    private final Environment environment;
    private final AuthMetricsService metrics;
    private final UserCacheService userCacheService;
    private final String dummyPasswordHash;

    public AuthService(
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            TokenRevocationService tokenRevocationService,
            AuthEventPublisher eventPublisher,
            AuthProperties properties,
            ObjectProvider<RateLimitService> rateLimitServiceProvider,
            Environment environment,
            AuthMetricsService metrics,
            UserCacheService userCacheService
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.tokenRevocationService = tokenRevocationService;
        this.eventPublisher = eventPublisher;
        this.properties = properties;
        this.rateLimitServiceProvider = rateLimitServiceProvider;
        this.environment = environment;
        this.metrics = metrics;
        this.userCacheService = userCacheService;
        this.dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public AuthSessionResult register(RegisterRequest request) {
        var sample = metrics.startRegister();
        boolean success = false;
        try {
            String normalizedEmail = request.email().trim().toLowerCase();
            String cleanUsername = request.username().trim();

            if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
                throw new EmailAlreadyExistsException(normalizedEmail);
            }

            User user = new User();
            user.setUsername(cleanUsername);
            user.setEmail(normalizedEmail);
            user.setPasswordHash(passwordEncoder.encode(request.password()));
            user.setRole(Role.USER);
            user.setEnabled(true);

            User saved = userRepository.save(user);
            eventPublisher.publishUserRegistered(saved);
            log.info("Registered new user id={} email={}", saved.getId(), saved.getEmail());
            success = true;

            return issueSession(saved, UUID.randomUUID().toString());
        } finally {
            metrics.stopRegister(sample, success);
        }
    }

    @Transactional
    public AuthSessionResult login(LoginRequest request) {
        var sample = metrics.startLogin();
        boolean success = false;
        try {
            String normalizedEmail = request.email().trim().toLowerCase();
            enforceAccountLoginRateLimit(normalizedEmail);

            User user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);

            if (user == null) {
                // Execute constant-cost BCrypt verification to mitigate user-enumeration timing side channels.
                passwordEncoder.matches(request.password(), dummyPasswordHash);
                throw new InvalidCredentialsException();
            }

            if (!user.isEnabled() || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
                throw new InvalidCredentialsException();
            }

            log.info("User authenticated id={} role={}", user.getId(), user.getRole().getClientValue());
            success = true;
            return issueSession(user, UUID.randomUUID().toString());
        } finally {
            metrics.stopLogin(sample, success);
        }
    }

    private void enforceAccountLoginRateLimit(String normalizedEmail) {
        RateLimitService rateLimitService = rateLimitServiceProvider.getIfAvailable();
        if (rateLimitService == null) {
            return;
        }
        String rawLimit = environment.getProperty("app.rate-limit.login-account-per-15-minutes", "10");
        int accountLimit;
        try {
            accountLimit = Integer.parseInt(rawLimit);
        } catch (Exception ex) {
            accountLimit = 10;
        }
        if (accountLimit <= 0) {
            return;
        }

        String accountHash = TokenHashUtils.sha256Hex(normalizedEmail);
        String accountKey = "auth:rl:login:account:" + accountHash;
        try {
            boolean allowed = rateLimitService.tryConsume(accountKey, accountLimit, Duration.ofMinutes(15));
            if (!allowed) {
                log.warn("Account login rate limit exceeded for accountHash={}", accountHash);
                throw new TooManyRequestsException("Too many login attempts for this account. Try again later.");
            }
        } catch (RateLimitStoreUnavailableException ex) {
            log.error("Rate limit store unavailable during account login check", ex);
            throw ex;
        }
    }

    @Transactional(noRollbackFor = InvalidTokenException.class)
    public AuthSessionResult refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new InvalidTokenException("Refresh token is missing");
        }

        String tokenHash = TokenHashUtils.sha256Hex(rawRefreshToken);
        RefreshToken existing = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new InvalidTokenException("Refresh token is invalid"));

        if (existing.isRevoked()) {
            refreshTokenRepository.revokeFamily(existing.getFamilyId());
            log.warn("Refresh token reuse detected for userId={} familyId={}",
                    existing.getUser().getId(), existing.getFamilyId());
            throw new InvalidTokenException("Refresh token has been revoked");
        }

        if (existing.getExpiresAt().isBefore(Instant.now())) {
            existing.setRevoked(true);
            refreshTokenRepository.save(existing);
            throw new InvalidTokenException("Refresh token has expired");
        }

        User user = existing.getUser();
        if (!user.isEnabled()) {
            throw new InvalidTokenException("User account is disabled");
        }

        AuthSessionResult rotated = issueSession(user, existing.getFamilyId());
        existing.setRevoked(true);
        existing.setReplacedByHash(TokenHashUtils.sha256Hex(rotated.rawRefreshToken()));
        refreshTokenRepository.save(existing);

        return rotated;
    }

    @Transactional
    public void logout(String rawRefreshToken, String bearerToken) {
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            String tokenHash = TokenHashUtils.sha256Hex(rawRefreshToken);
            refreshTokenRepository.findByTokenHash(tokenHash).ifPresent(rt -> {
                rt.setRevoked(true);
                refreshTokenRepository.save(rt);
            });
        }

        if (bearerToken != null && !bearerToken.isBlank()) {
            try {
                Claims claims = jwtService.parseAndValidate(bearerToken);
                String jti = claims.getId();
                Instant exp = claims.getExpiration().toInstant();
                Duration remaining = Duration.between(Instant.now(), exp);
                tokenRevocationService.revokeAccessToken(jti, remaining);
            } catch (JwtException | IllegalArgumentException ignored) {
                // Token already invalid or expired.
            }
        }
    }

    @Transactional(readOnly = true)
    public UserDto getCurrentUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return UserDto.fromEntity(user);
    }

    @Transactional(readOnly = true)
    public List<UserDto> listUsers() {
        return userRepository.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .map(UserDto::fromEntity)
                .toList();
    }

    @Transactional
    public UserDto updateUserRole(Long userId, Role role) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        user.setRole(role);
        User saved = userRepository.save(user);
        refreshTokenRepository.revokeAllForUser(saved.getId());
        userCacheService.evictUser(saved.getId());
        log.info("Admin updated role for userId={} to {} and revoked refresh tokens",
                saved.getId(), saved.getRole());
        return UserDto.fromEntity(saved);
    }

    @Transactional
    public UserDto updateUserStatus(Long userId, boolean enabled) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        user.setEnabled(enabled);
        if (!enabled) {
            refreshTokenRepository.revokeAllForUser(userId);
        }
        User saved = userRepository.save(user);
        userCacheService.evictUser(saved.getId());
        log.info("Admin updated enabled={} for userId={}", saved.isEnabled(), saved.getId());
        return UserDto.fromEntity(saved);
    }

    private AuthSessionResult issueSession(User user, String familyId) {
        String accessToken = jwtService.generateAccessToken(user);
        String rawRefreshToken = TokenHashUtils.generateOpaqueToken();

        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setTokenHash(TokenHashUtils.sha256Hex(rawRefreshToken));
        refreshToken.setFamilyId(familyId);
        refreshToken.setUser(user);
        refreshToken.setExpiresAt(Instant.now().plusSeconds(properties.jwt().refreshTokenExpirationSeconds()));
        refreshToken.setRevoked(false);
        refreshTokenRepository.save(refreshToken);

        AuthResponse response = AuthResponse.of(
                UserDto.fromEntity(user),
                accessToken,
                jwtService.getAccessTokenExpirationSeconds()
        );
        return new AuthSessionResult(response, rawRefreshToken);
    }
}