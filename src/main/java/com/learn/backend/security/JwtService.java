package com.learn.backend.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Issues and verifies access tokens: HS256 JWTs signed with JWT_SECRET, subject = user id, plus the username.
 * The app refuses to start if JWT_SECRET is missing or shorter than 32 bytes.
 */
@Component
public class JwtService {

    public static final Duration ACCESS_TOKEN_TTL = Duration.ofMinutes(15);
    static final int MIN_SECRET_BYTES = 32;
    private static final String USERNAME_CLAIM = "username";

    private final SecretKey key;
    private final Clock clock;

    public JwtService(@Value("${jwt.secret:}") String secret, Clock clock) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET is not set. Add JWT_SECRET (at least " + MIN_SECRET_BYTES
                    + " random bytes, e.g. the output of `openssl rand -base64 48`) to .env or the environment.");
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET is too short: it must be at least " + MIN_SECRET_BYTES
                    + " bytes (it is " + bytes.length + "). Generate one with `openssl rand -base64 48`.");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.clock = clock;
    }

    public String createAccessToken(UUID userId, String username) {
        Instant now = clock.instant();
        return Jwts.builder()
                .subject(userId.toString())
                .claim(USERNAME_CLAIM, username)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ACCESS_TOKEN_TTL)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * @throws io.jsonwebtoken.ExpiredJwtException if expired
     * @throws JwtException if the signature, format or subject is invalid
     */
    public AuthUser parseAccessToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();
        try {
            return new AuthUser(UUID.fromString(claims.getSubject()), claims.get(USERNAME_CLAIM, String.class));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new JwtException("Access token has no valid subject");
        }
    }
}
