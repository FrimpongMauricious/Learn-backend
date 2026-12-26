package com.learn.backend.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory sliding-window limit for login and register: {@value #MAX_ATTEMPTS} attempts per key (endpoint + IP)
 * per 15 minutes. Every attempt counts, successful or not. Per instance only: with several backend instances each
 * keeps its own count.
 */
@Component
public class AuthRateLimiter {

    public static final int MAX_ATTEMPTS = 10;
    public static final Duration WINDOW = Duration.ofMinutes(15);

    private final Map<String, Deque<Long>> attempts = new ConcurrentHashMap<>();
    private final Clock clock;
    private final int maxAttempts;
    private final long windowMs;

    @Autowired
    public AuthRateLimiter(Clock clock) {
        this(clock, MAX_ATTEMPTS, WINDOW);
    }

    AuthRateLimiter(Clock clock, int maxAttempts, Duration window) {
        this.clock = clock;
        this.maxAttempts = maxAttempts;
        this.windowMs = window.toMillis();
    }

    /** Records an attempt. Returns 0 if allowed, else how many ms until the next attempt is allowed. */
    public long tryAcquire(String key) {
        long now = clock.millis();
        Deque<Long> times = attempts.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && times.peekFirst() <= now - windowMs) {
                times.pollFirst();
            }
            if (times.size() >= maxAttempts) {
                return Math.max(1, times.peekFirst() + windowMs - now);
            }
            times.addLast(now);
            return 0;
        }
    }

    /** Drops keys whose attempts have all aged out, so the map doesn't grow without bound. */
    @Scheduled(fixedDelay = 5 * 60 * 1000L)
    public void prune() {
        long cutoff = clock.millis() - windowMs;
        attempts.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                Long last = e.getValue().peekLast();
                return last == null || last <= cutoff;
            }
        });
    }
}
