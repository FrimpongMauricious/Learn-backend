package com.learn.backend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * 429 after too many POSTs to /api/auth/login or /api/auth/register from one IP. Uses the connection's remote
 * address; behind a reverse proxy, configure server.forward-headers-strategy so that is the client's IP.
 * Not a Spring bean, so it only runs inside the security chain.
 */
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final Set<String> LIMITED_PATHS = Set.of("/api/auth/login", "/api/auth/register");

    private final AuthRateLimiter limiter;
    private final SecurityErrorWriter errors;

    public AuthRateLimitFilter(AuthRateLimiter limiter, SecurityErrorWriter errors) {
        this.limiter = limiter;
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !"POST".equalsIgnoreCase(request.getMethod()) || !LIMITED_PATHS.contains(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        long retryAfterMs = limiter.tryAcquire(path + "|" + request.getRemoteAddr());
        if (retryAfterMs > 0) {
            long seconds = (retryAfterMs + 999) / 1000;
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(seconds));
            errors.write(response, HttpStatus.TOO_MANY_REQUESTS, "Too many attempts. Try again in "
                    + ((seconds + 59) / 60) + " minute(s).");
            return;
        }
        chain.doFilter(request, response);
    }
}
