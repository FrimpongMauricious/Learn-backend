package com.learn.backend.security;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AuthRateLimiterTest {

    private final TestClock clock = new TestClock(Instant.parse("2026-12-26T10:00:00Z"));
    private final AuthRateLimiter limiter = new AuthRateLimiter(clock);

    @Test
    void allowsTenPerWindowThenRefusesUntilTheOldestAgesOut() {
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.tryAcquire("login|1.2.3.4")).isZero();
            clock.advance(Duration.ofSeconds(1));
        }
        long retryAfter = limiter.tryAcquire("login|1.2.3.4");
        assertThat(retryAfter).isEqualTo(Duration.ofMinutes(15).minusSeconds(10).toMillis());
        assertThat(limiter.tryAcquire("login|5.6.7.8")).isZero(); // other IPs unaffected

        clock.advance(Duration.ofMillis(retryAfter));
        assertThat(limiter.tryAcquire("login|1.2.3.4")).isZero();
    }

    @Test
    void pruneDropsIdleKeys() {
        limiter.tryAcquire("a");
        clock.advance(Duration.ofMinutes(16));
        limiter.prune();
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.tryAcquire("a")).isZero();
        }
    }
}
