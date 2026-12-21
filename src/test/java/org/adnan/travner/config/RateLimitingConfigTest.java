package org.adnan.travner.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitingConfigTest {

    private final RateLimitingConfig rateLimiter = new RateLimitingConfig();

    @Test
    void allowApiRejectsRequestWithRetryAfterAfterBurst() {
        for (int i = 0; i < 100; i++) {
            assertThat(rateLimiter.allowApi("ip:198.51.100.10").allowed()).isTrue();
        }

        RateLimitDecision blocked = rateLimiter.allowApi("ip:198.51.100.10");

        assertThat(blocked.allowed()).isFalse();
        assertThat(blocked.retryAfterSeconds()).isPositive();
    }

    @Test
    void loginAndRefreshUseSeparateBuckets() {
        for (int i = 0; i < 5; i++) {
            assertThat(rateLimiter.allowLogin("ip:198.51.100.11").allowed()).isTrue();
        }

        assertThat(rateLimiter.allowLogin("ip:198.51.100.11").allowed()).isFalse();
        assertThat(rateLimiter.allowRefresh("ip:198.51.100.11").allowed()).isTrue();
    }

    @Test
    void aiRequestsUseTheirOwnTighterBucket() {
        for (int i = 0; i < 10; i++) {
            assertThat(rateLimiter.allowAi("ip:198.51.100.12").allowed()).isTrue();
        }

        assertThat(rateLimiter.allowAi("ip:198.51.100.12").allowed()).isFalse();
        assertThat(rateLimiter.allowApi("ip:198.51.100.12").allowed()).isTrue();
    }

    @Test
    void hourLongWindowIsStillEnforcedAfterSeveralMinutes() {
        MutableClock clock = new MutableClock();
        RateLimitingConfig limiter = new RateLimitingConfig(clock);

        for (int i = 0; i < 3; i++) {
            assertThat(limiter.allow("reset-email:a@example.com", 3, 60).allowed()).isTrue();
        }
        assertThat(limiter.allow("reset-email:a@example.com", 3, 60).allowed()).isFalse();

        // Previously the entry expired ~1 minute after creation and the cap reset.
        clock.advance(java.time.Duration.ofMinutes(5));
        RateLimitDecision blocked = limiter.allow("reset-email:a@example.com", 3, 60);
        assertThat(blocked.allowed()).isFalse();
        assertThat(blocked.retryAfterSeconds()).isGreaterThan(50 * 60);

        clock.advance(java.time.Duration.ofMinutes(56));
        assertThat(limiter.allow("reset-email:a@example.com", 3, 60).allowed()).isTrue();
    }

    @Test
    void uploadLimitIsPerHour() {
        MutableClock clock = new MutableClock();
        RateLimitingConfig limiter = new RateLimitingConfig(clock);

        for (int i = 0; i < 10; i++) {
            assertThat(limiter.allowUpload("ip:198.51.100.13").allowed()).isTrue();
            clock.advance(java.time.Duration.ofMinutes(2));
        }
        assertThat(limiter.allowUpload("ip:198.51.100.13").allowed()).isFalse();
    }

    @Test
    void minuteWindowStillResets() {
        MutableClock clock = new MutableClock();
        RateLimitingConfig limiter = new RateLimitingConfig(clock);

        for (int i = 0; i < 5; i++) {
            assertThat(limiter.allowLogin("ip:198.51.100.14").allowed()).isTrue();
        }
        assertThat(limiter.allowLogin("ip:198.51.100.14").allowed()).isFalse();

        clock.advance(java.time.Duration.ofSeconds(61));
        assertThat(limiter.allowLogin("ip:198.51.100.14").allowed()).isTrue();
    }

    @Test
    void accountPausesAfterTenFailuresWhateverTheIp() {
        MutableClock clock = new MutableClock();
        RateLimitingConfig limiter = new RateLimitingConfig(clock);

        for (int i = 0; i < 9; i++) {
            limiter.recordLoginFailure("Alice");
        }
        assertThat(limiter.loginLockoutSeconds("alice")).isZero();

        limiter.recordLoginFailure(" alice ");
        assertThat(limiter.loginLockoutSeconds("ALICE")).isBetween(14 * 60L, 15 * 60L);
        assertThat(limiter.loginLockoutSeconds("bob")).isZero();

        clock.advance(java.time.Duration.ofMinutes(16));
        assertThat(limiter.loginLockoutSeconds("alice")).isZero();
    }

    @Test
    void aiDailyCapAllowsThirtyPerDay() {
        MutableClock clock = new MutableClock();
        RateLimitingConfig limiter = new RateLimitingConfig(clock);

        for (int i = 0; i < 30; i++) {
            assertThat(limiter.allowAiDaily("user:u1").allowed()).isTrue();
            clock.advance(java.time.Duration.ofMinutes(10)); // 30 calls over 5 hours: still one day
        }
        RateLimitDecision denied = limiter.allowAiDaily("user:u1");
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isPositive();
        assertThat(limiter.allowAiDaily("user:u2").allowed()).isTrue();

        clock.advance(java.time.Duration.ofHours(24));
        assertThat(limiter.allowAiDaily("user:u1").allowed()).isTrue();
    }

    @Test
    void successfulLoginClearsFailures() {
        RateLimitingConfig limiter = new RateLimitingConfig(new MutableClock());
        for (int i = 0; i < 10; i++) {
            limiter.recordLoginFailure("carol");
        }
        assertThat(limiter.loginLockoutSeconds("carol")).isPositive();

        limiter.clearLoginFailures("carol");
        assertThat(limiter.loginLockoutSeconds("carol")).isZero();
    }

    private static final class MutableClock extends java.time.Clock {
        private java.time.Instant now = java.time.Instant.parse("2026-01-01T00:00:00Z");

        void advance(java.time.Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public java.time.ZoneId getZone() {
            return java.time.ZoneOffset.UTC;
        }

        @Override
        public java.time.Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public java.time.Instant instant() {
            return now;
        }
    }
}
