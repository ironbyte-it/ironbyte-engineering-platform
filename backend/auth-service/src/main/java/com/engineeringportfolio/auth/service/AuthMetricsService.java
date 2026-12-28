package com.engineeringportfolio.auth.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * Central place for authentication-related metrics.
 *
 * <p>Metrics are tagged by outcome so operators can distinguish successful authentications
 * from failures, and spot abuse patterns (repeated login failures, rate-limit rejections).
 */
@Service
public class AuthMetricsService {

    private final Timer loginTimer;
    private final Timer registerTimer;
    private final Timer refreshTimer;
    private final Timer jwtValidationTimer;
    private final Timer dbLookupTimer;
    private final Timer redisTimer;

    private final Counter loginSuccessCounter;
    private final Counter loginFailureCounter;
    private final Counter registerSuccessCounter;
    private final Counter registerFailureCounter;
    private final Counter refreshSuccessCounter;
    private final Counter refreshFailureCounter;
    private final Counter rateLimitRejectedCounter;
    private final Counter jwtRejectedCounter;

    private final MeterRegistry registry;

    public AuthMetricsService(MeterRegistry registry) {
        this.registry = registry;
        loginTimer = Timer.builder("auth.login.latency").register(registry);
        registerTimer = Timer.builder("auth.register.latency").register(registry);
        refreshTimer = Timer.builder("auth.refresh.latency").register(registry);
        jwtValidationTimer = Timer.builder("auth.jwt.validation.latency").register(registry);
        dbLookupTimer = Timer.builder("auth.db.lookup.latency").register(registry);
        redisTimer = Timer.builder("auth.redis.latency").register(registry);

        loginSuccessCounter = Counter.builder("auth.login.success").register(registry);
        loginFailureCounter = Counter.builder("auth.login.failure").register(registry);
        registerSuccessCounter = Counter.builder("auth.register.success").register(registry);
        registerFailureCounter = Counter.builder("auth.register.failure").register(registry);
        refreshSuccessCounter = Counter.builder("auth.refresh.success").register(registry);
        refreshFailureCounter = Counter.builder("auth.refresh.failure").register(registry);
        rateLimitRejectedCounter = Counter.builder("auth.rate.limit.rejected").register(registry);
        jwtRejectedCounter = Counter.builder("auth.jwt.rejected").register(registry);
    }

    public Timer.Sample startLogin() {
        return Timer.start(registry);
    }

    public void stopLogin(Timer.Sample sample, boolean success) {
        sample.stop(loginTimer);
        if (success) {
            loginSuccessCounter.increment();
        } else {
            loginFailureCounter.increment();
        }
    }

    public Timer.Sample startRegister() {
        return Timer.start(registry);
    }

    public void stopRegister(Timer.Sample sample, boolean success) {
        sample.stop(registerTimer);
        if (success) {
            registerSuccessCounter.increment();
        } else {
            registerFailureCounter.increment();
        }
    }

    public Timer.Sample startRefresh() {
        return Timer.start(registry);
    }

    public void stopRefresh(Timer.Sample sample, boolean success) {
        sample.stop(refreshTimer);
        if (success) {
            refreshSuccessCounter.increment();
        } else {
            refreshFailureCounter.increment();
        }
    }

    public Timer.Sample startJwtValidation() {
        return Timer.start(registry);
    }

    public void stopJwtValidation(Timer.Sample sample, boolean rejected) {
        sample.stop(jwtValidationTimer);
        if (rejected) {
            jwtRejectedCounter.increment();
        }
    }

    public Timer.Sample startDbLookup() {
        return Timer.start(registry);
    }

    public void stopDbLookup(Timer.Sample sample) {
        sample.stop(dbLookupTimer);
    }

    public Timer.Sample startRedis() {
        return Timer.start(registry);
    }

    public void stopRedis(Timer.Sample sample) {
        sample.stop(redisTimer);
    }

    public void incrementRateLimitRejected() {
        rateLimitRejectedCounter.increment();
    }
}
