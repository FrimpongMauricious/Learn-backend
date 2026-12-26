package com.learn.backend.security;

/** The JWT secret used by tests (never the real one). */
public final class TestTokens {

    public static final String SECRET = "test-only-jwt-secret-0123456789-abcdefghijklmnop";
    public static final String SECRET_PROPERTY = "jwt.secret=" + SECRET;

    private TestTokens() {
    }
}
