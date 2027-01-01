package com.engineeringportfolio.auth.service;

import com.engineeringportfolio.auth.repository.RefreshTokenRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.annotation.Scheduled;

import java.lang.reflect.Method;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RefreshTokenCleanupServiceTest {

    @Test
    void deletesTokensExpiredBeforeNow() {
        RefreshTokenRepository repository = mock(RefreshTokenRepository.class);
        when(repository.deleteExpiredBefore(any(Instant.class))).thenReturn(3);
        RefreshTokenCleanupService service = new RefreshTokenCleanupService(repository);

        Instant before = Instant.now();
        service.cleanupExpiredTokens();
        Instant after = Instant.now();

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(repository).deleteExpiredBefore(cutoff.capture());
        assertThat(cutoff.getValue()).isBetween(before, after);
    }

    @Test
    void cleanupIsScheduledAndTransactional() throws Exception {
        Method method = RefreshTokenCleanupService.class.getMethod("cleanupExpiredTokens");

        assertThat(method.getAnnotation(Scheduled.class)).isNotNull();
        assertThat(method.getAnnotation(org.springframework.transaction.annotation.Transactional.class)).isNotNull();
    }
}
