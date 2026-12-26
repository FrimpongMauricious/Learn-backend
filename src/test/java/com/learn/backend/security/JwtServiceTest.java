package com.learn.backend.security;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private final TestClock clock = new TestClock(Instant.parse("2026-12-26T10:00:00Z"));
    private final JwtService jwt = new JwtService(TestTokens.SECRET, clock);

    @Test
    void roundTripsSubjectAndUsername() {
        UUID id = UUID.randomUUID();
        AuthUser user = jwt.parseAccessToken(jwt.createAccessToken(id, "alice"));
        assertThat(user.id()).isEqualTo(id);
        assertThat(user.username()).isEqualTo("alice");
    }

    @Test
    void expiresAfter15Minutes() {
        String token = jwt.createAccessToken(UUID.randomUUID(), "alice");
        clock.advance(Duration.ofMinutes(14));
        jwt.parseAccessToken(token);
        clock.advance(Duration.ofMinutes(1).plusSeconds(1));
        assertThatThrownBy(() -> jwt.parseAccessToken(token)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void rejectsATokenSignedWithAnotherSecret() {
        JwtService other = new JwtService("another-secret-that-is-also-long-enough-123456", clock);
        String token = other.createAccessToken(UUID.randomUUID(), "mallory");
        assertThatThrownBy(() -> jwt.parseAccessToken(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsGarbage() {
        assertThatThrownBy(() -> jwt.parseAccessToken("not-a-jwt")).isInstanceOf(JwtException.class);
    }

    @Test
    void failsFastWithoutASecret() {
        assertThatThrownBy(() -> new JwtService("", clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET is not set");
        assertThatThrownBy(() -> new JwtService(null, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET is not set");
    }

    @Test
    void failsFastWithAShortSecret() {
        assertThatThrownBy(() -> new JwtService("x".repeat(31), clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("at least 32 bytes");
        new JwtService("x".repeat(32), clock); // exactly 32 is fine
    }
}
