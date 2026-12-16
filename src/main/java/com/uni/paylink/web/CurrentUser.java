package com.uni.paylink.web;

import com.uni.paylink.security.AuthenticatedUser;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

/**
 * Reads the logged-in user id from the security context.
 *
 * <p>The JWT filter stores an {@link AuthenticatedUser} principal whose {@code userId} is the token
 * subject, so controllers read that record. The {@link UUID} and {@link String} fallbacks keep unit
 * tests that build a plain {@code Authentication} working without issuing a token. Controllers never
 * take a user id from the request: a client must not be able to act on another user's wallet.
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static UUID id(Authentication authentication) {
        if (authentication == null) {
            throw unauthorized();
        }
        if (authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId();
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof UUID userId) {
            return userId;
        }
        return parse(authentication.getName());
    }

    private static UUID parse(String name) {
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
