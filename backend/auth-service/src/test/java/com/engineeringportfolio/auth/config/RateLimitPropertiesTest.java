package com.engineeringportfolio.auth.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(BindingConfig.class);

    @Test
    void validConfigurationBindsAllTypedValues() {
        runner.withPropertyValues(
                "app.rate-limit.login-per-minute=21",
                "app.rate-limit.login-account-per-15-minutes=11",
                "app.rate-limit.register-per-minute=12",
                "app.rate-limit.refresh-per-minute=31",
                "app.rate-limit.trust-forwarded-headers=true",
                "app.rate-limit.trusted-proxies=127.0.0.1,10.0.0.0/8"
        ).run(context -> {
            assertThat(context).hasNotFailed();
            RateLimitProperties properties = context.getBean(RateLimitProperties.class);
            assertThat(properties.loginPerMinute()).isEqualTo(21);
            assertThat(properties.loginAccountPer15Minutes()).isEqualTo(11);
            assertThat(properties.registerPerMinute()).isEqualTo(12);
            assertThat(properties.refreshPerMinute()).isEqualTo(31);
            assertThat(properties.trustForwardedHeaders()).isTrue();
            assertThat(properties.trustedProxies()).containsExactly("127.0.0.1", "10.0.0.0/8");
        });
    }

    @Test
    void zeroNegativeOrNonNumericLimitsFailStartup() {
        for (String invalid : List.of("app.rate-limit.login-per-minute=0",
                "app.rate-limit.login-account-per-15-minutes=-1",
                "app.rate-limit.register-per-minute=0",
                "app.rate-limit.refresh-per-minute=not-a-number")) {
            runner.withPropertyValues(
                    "app.rate-limit.login-per-minute=20",
                    "app.rate-limit.login-account-per-15-minutes=10",
                    "app.rate-limit.register-per-minute=10",
                    "app.rate-limit.refresh-per-minute=30",
                    "app.rate-limit.trust-forwarded-headers=false",
                    "app.rate-limit.trusted-proxies=127.0.0.1,::1",
                    invalid
            ).run(context -> assertThat(context).as("invalid property %s", invalid).hasFailed());
        }
    }

    @Test
    void invalidOrWildcardTrustedProxiesFailStartup() {
        for (String invalid : List.of("not-a-cidr", "10.0.0.0/33", "0.0.0.0/0")) {
            runner.withPropertyValues(
                    "app.rate-limit.login-per-minute=20",
                    "app.rate-limit.login-account-per-15-minutes=10",
                    "app.rate-limit.register-per-minute=10",
                    "app.rate-limit.refresh-per-minute=30",
                    "app.rate-limit.trust-forwarded-headers=true",
                    "app.rate-limit.trusted-proxies=" + invalid
            ).run(context -> assertThat(context).as("invalid proxy %s", invalid).hasFailed());
        }
    }

    @Test
    void trustingForwardedHeadersWithoutAnyTrustedProxyFailsStartup() {
        runner.withPropertyValues(
                "app.rate-limit.login-per-minute=20",
                "app.rate-limit.login-account-per-15-minutes=10",
                "app.rate-limit.register-per-minute=10",
                "app.rate-limit.refresh-per-minute=30",
                "app.rate-limit.trust-forwarded-headers=true",
                "app.rate-limit.trusted-proxies="
        ).run(context -> assertThat(context).hasFailed());
    }

    @Configuration
    @EnableConfigurationProperties(RateLimitProperties.class)
    static class BindingConfig {
    }
}
