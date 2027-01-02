package com.engineeringportfolio.auth.service;

import com.engineeringportfolio.auth.repository.RefreshTokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Purges expired and revoked refresh-token rows so the table does not grow without bound.
 *
 * <p>Expired tokens are already rejected during refresh; deleting them is a storage hygiene
 * task. The schedule is configurable through {@code app.jwt.refresh-token-cleanup-*}.
 */
@Service
public class RefreshTokenCleanupService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenCleanupService.class);

    private final RefreshTokenRepository refreshTokenRepository;

    public RefreshTokenCleanupService(RefreshTokenRepository refreshTokenRepository) {
        this.refreshTokenRepository = refreshTokenRepository;
    }

    @Scheduled(
            fixedDelayString = "${app.jwt.refresh-token-cleanup-interval-ms:3600000}",
            initialDelayString = "${app.jwt.refresh-token-cleanup-initial-delay-ms:60000}"
    )
    @Transactional
    public void cleanupExpiredTokens() {
        int deleted = refreshTokenRepository.deleteExpiredBefore(Instant.now());
        if (deleted > 0) {
            log.info("Deleted {} expired refresh tokens", deleted);
        }
    }
}
