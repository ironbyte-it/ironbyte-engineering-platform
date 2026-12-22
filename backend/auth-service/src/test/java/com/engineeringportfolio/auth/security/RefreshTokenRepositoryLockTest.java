package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.repository.RefreshTokenRepository;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Lock;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class RefreshTokenRepositoryLockTest {

    @Test
    void findByTokenHashUsesPessimisticWriteLock() throws Exception {
        Method method = RefreshTokenRepository.class.getMethod("findByTokenHash", String.class);
        Lock lock = method.getAnnotation(Lock.class);
        assertNotNull(lock);
        assertEquals(LockModeType.PESSIMISTIC_WRITE, lock.value());
    }
}