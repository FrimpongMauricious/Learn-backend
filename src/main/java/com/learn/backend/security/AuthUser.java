package com.learn.backend.security;

import java.util.UUID;

/** The authenticated user, taken from a valid access token. Inject with {@code @AuthenticationPrincipal}. */
public record AuthUser(UUID id, String username) {
}
