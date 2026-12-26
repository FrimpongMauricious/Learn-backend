package com.learn.backend.service;

import com.learn.backend.dto.request.LoginRequest;
import com.learn.backend.dto.request.UserRegisterRequest;
import com.learn.backend.dto.response.AuthResponse;
import com.learn.backend.dto.response.TokenPairResponse;
import com.learn.backend.entity.RefreshToken;
import com.learn.backend.entity.User;
import com.learn.backend.exception.UnauthorizedException;
import com.learn.backend.repository.RefreshTokenRepository;
import com.learn.backend.security.JwtService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Register, login, refresh (with rotation and reuse detection) and logout. Refresh tokens are 32 random bytes,
 * base64url; only their SHA-256 hash is stored. Tokens and passwords are never logged.
 */
@Service
public class AuthService {

    public static final Duration REFRESH_TOKEN_TTL = Duration.ofDays(30);
    private static final int REFRESH_TOKEN_BYTES = 32;
    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserService userService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtService jwtService;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public AuthService(UserService userService, RefreshTokenRepository refreshTokenRepository,
                       JwtService jwtService, Clock clock) {
        this.userService = userService;
        this.refreshTokenRepository = refreshTokenRepository;
        this.jwtService = jwtService;
        this.clock = clock;
    }

    @Transactional
    public AuthResponse register(UserRegisterRequest request) {
        User user = userService.createUser(request);
        return issue(user);
    }

    /** Wrong email and wrong password give the identical 401 "Invalid credentials". */
    @Transactional
    public AuthResponse login(LoginRequest request) {
        User user = userService.authenticate(request);
        return issue(user);
    }

    /**
     * Rotates the refresh token: the presented one is revoked and a new pair issued. Presenting an already-revoked
     * token (rotated away or logged out; a well-behaved client discards both) means someone else has a copy, so
     * every active refresh token of that user is revoked too. The transaction still commits when that 401 is
     * thrown, so the revocation sticks.
     */
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public TokenPairResponse refresh(String rawToken) {
        Instant now = clock.instant();
        RefreshToken token = refreshTokenRepository.findByTokenHashForUpdate(hash(rawToken))
                .orElseThrow(() -> new UnauthorizedException("Invalid refresh token"));
        User user = token.getUser();
        if (token.getRevokedAt() != null) {
            int revoked = refreshTokenRepository.revokeAllForUser(user.getId(), now);
            log.warn("Refresh token reuse detected for user {}; revoked {} active refresh token(s)",
                    user.getId(), revoked);
            throw new UnauthorizedException("Refresh token has been revoked; please log in again");
        }
        if (!token.getExpiresAt().isAfter(now)) {
            throw new UnauthorizedException("Refresh token expired; please log in again");
        }
        String nextRaw = newRawToken();
        RefreshToken next = refreshTokenRepository.save(newRow(user, nextRaw, now));
        token.setRevokedAt(now);
        token.setReplacedBy(next.getId());
        return new TokenPairResponse(jwtService.createAccessToken(user.getId(), user.getUsername()), nextRaw);
    }

    /** Revokes the token if it belongs to the current user. Unknown, foreign or already-revoked tokens: no-op. */
    @Transactional
    public void logout(UUID currentUserId, String rawToken) {
        refreshTokenRepository.findByTokenHashForUpdate(hash(rawToken))
                .filter(t -> t.getUser().getId().equals(currentUserId))
                .filter(t -> t.getRevokedAt() == null)
                .ifPresent(t -> t.setRevokedAt(clock.instant()));
    }

    /** Daily: rows past their expiry are useless (an expired token is refused anyway). */
    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    public void deleteExpiredTokens() {
        int deleted = refreshTokenRepository.deleteExpiredBefore(clock.instant());
        if (deleted > 0) {
            log.info("Deleted {} expired refresh token(s)", deleted);
        }
    }

    private AuthResponse issue(User user) {
        String raw = newRawToken();
        refreshTokenRepository.save(newRow(user, raw, clock.instant()));
        return new AuthResponse(jwtService.createAccessToken(user.getId(), user.getUsername()), raw,
                userService.toResponse(user));
    }

    private RefreshToken newRow(User user, String raw, Instant now) {
        return RefreshToken.builder()
                .user(user)
                .tokenHash(hash(raw))
                .createdAt(now)
                .expiresAt(now.plus(REFRESH_TOKEN_TTL))
                .build();
    }

    private String newRawToken() {
        byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
