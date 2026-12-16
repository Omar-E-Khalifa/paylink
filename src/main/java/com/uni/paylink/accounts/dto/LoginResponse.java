package com.uni.paylink.accounts.dto;

/**
 * Response returned after successful authentication on {@code POST /api/auth/login}.
 *
 * @param accessToken signed Bearer JWT
 * @param tokenType   token scheme, always {@code "Bearer"}
 * @param expiresIn   token lifetime in seconds
 * @param user        the authenticated account summary
 */
public record LoginResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        UserView user) {
}
