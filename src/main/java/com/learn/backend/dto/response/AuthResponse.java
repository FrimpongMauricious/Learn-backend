package com.learn.backend.dto.response;

/** Register / login: a 15-minute access token, a 30-day refresh token and the user. */
public record AuthResponse(String accessToken, String refreshToken, UserResponse user) {
}
