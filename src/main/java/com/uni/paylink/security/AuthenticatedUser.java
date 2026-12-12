package com.uni.paylink.security;

import java.util.Objects;
import java.util.UUID;

/**
 * Immutable authenticated principal stored in the {@code SecurityContext} for a verified JWT.
 */
public record AuthenticatedUser(UUID userId, UserRole role) {

    public AuthenticatedUser {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(role, "role must not be null");
    }
}
