package com.uni.paylink.security;

import org.springframework.security.core.AuthenticationException;

/**
 * Raised when a presented Bearer token is malformed, unsigned, tampered with, or expired.
 */
public class InvalidJwtException extends AuthenticationException {

    public InvalidJwtException(String message) {
        super(message);
    }

    public InvalidJwtException(String message, Throwable cause) {
        super(message, cause);
    }
}
