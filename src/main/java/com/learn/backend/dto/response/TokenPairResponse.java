package com.learn.backend.dto.response;

/** Refresh: a new access token and a new refresh token (the old refresh token is now revoked). */
public record TokenPairResponse(String accessToken, String refreshToken) {
}
