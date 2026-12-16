package com.uni.paylink.accounts.dto;

import com.uni.paylink.accounts.entity.User;
import java.util.UUID;

/**
 * Published view of an account (accounts/dto is the module's surface, ADR-0001).
 *
 * <p>The enum values are exposed as strings on purpose: another module may read this record
 * without depending on {@code accounts.enums}, which stays module-private.
 */
public record UserView(
        UUID id,
        String fullName,
        String email,
        String phone,
        String userType,
        String verificationLevel,
        String status) {

    public static UserView of(User user) {
        return new UserView(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getPhone(),
                user.getUserType() == null ? null : user.getUserType().name(),
                user.getVerificationLevel() == null ? null : user.getVerificationLevel().name(),
                user.getStatus() == null ? null : user.getStatus().name());
    }
}
