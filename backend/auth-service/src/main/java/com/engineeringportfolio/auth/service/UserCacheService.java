package com.engineeringportfolio.auth.service;

import com.engineeringportfolio.auth.entity.Role;
import org.springframework.cache.annotation.CacheEvict;
import com.engineeringportfolio.auth.repository.UserRepository;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Short-lived cache for user status and role.
 *
 * <p>Every authenticated request hits the database to verify that the user is still enabled
 * and that the role in the JWT matches the current role in the database. This cache avoids
 * that round-trip for a configurable window (default 60s).
 *
 * <p>Security contract: the cache is evicted whenever an account is disabled or a role is
 * changed, so a revoked/demoted user cannot remain authenticated beyond the TTL window.
 * Revocation of individual access tokens is still handled by Redis (TokenRevocationService)
 * and is NOT cached here.
 */
@Service
public class UserCacheService {

    public static final String USER_CACHE = "user";

    private final UserRepository userRepository;

    public UserCacheService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * Returns the enabled status and current role for a user, using the cache when fresh.
     */
    @Cacheable(value = USER_CACHE, key = "#userId", unless = "#result == null")
    public CachedUserState getUserState(Long userId) {
        return userRepository.findById(userId)
                .map(user -> new CachedUserState(
                        user.getId(),
                        user.getUsername(),
                        user.getEmail(),
                        user.isEnabled(),
                        user.getRole(),
                        user.getAvatarUrl()
                ))
                .orElse(null);
    }

    /**
     * Evicts the cached state for a user so the next authenticated request re-reads from DB.
     * Call this after disabling an account or changing a role.
     */
    @CacheEvict(value = USER_CACHE, key = "#userId")
    public void evictUser(Long userId) {
        // No-op body: the annotation handles the eviction.
    }

    public record CachedUserState(
            Long id,
            String username,
            String email,
            boolean enabled,
            Role role,
            String avatarUrl
    ) {}
}
