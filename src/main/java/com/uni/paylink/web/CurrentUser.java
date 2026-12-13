package com.uni.paylink.web;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

/**
 * Reads the logged-in user id from the security context.
 *
 * <p>Spring Security's JWT filter (Sprint 1, security owner) puts the user id in the token subject,
 * so {@code Authentication.getName()} is that UUID. Controllers never take a user id from the
 * request: a client must not be able to act on another user's wallet.
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static UUID id(Authentication authentication) {
        String name = authentication == null ? null : authentication.getName();
        if (name == null) {
            throw unauthorized();
        }
        try {
            return UUID.fromString(name);
        } catch (IllegalArgumentException notAUuid) {
            throw unauthorized();
        }
    }

    private static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                "The authenticated principal must be the user id (JWT subject)");
    }
}
