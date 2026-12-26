package com.learn.backend.security;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * The real security setup for @WebMvcTest slices: the filter chain, JWT service, error writer and rate limiter,
 * with a controllable clock. Test classes also need {@code @TestPropertySource(properties = TestTokens.SECRET_PROPERTY)}.
 */
@TestConfiguration
@Import({SecurityConfig.class, JwtService.class, SecurityErrorWriter.class, AuthRateLimiter.class})
public class WebSecurityTestConfig {

    @Bean
    public TestClock testClock() {
        return new TestClock(Instant.now());
    }

    @Bean
    public Clock clock(TestClock testClock) {
        return testClock;
    }

    /** "Bearer <token>" for the user, valid for 15 minutes from the clock's current time. */
    public static String bearer(JwtService jwt, UUID userId) {
        return "Bearer " + jwt.createAccessToken(userId, "user-" + userId.toString().substring(0, 8));
    }
}
