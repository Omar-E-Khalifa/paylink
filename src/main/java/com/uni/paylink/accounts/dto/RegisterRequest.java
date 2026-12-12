package com.uni.paylink.accounts.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Self-registration of a customer (US-01).
 *
 * <p>The three fields of the story (name, phone, email) are all required, and a missing one is
 * rejected before anything is created; the answer lists the field (see
 * {@code ValidationExceptionHandler}). Staff accounts use the same body, so a contact number is
 * required for them too.
 *
 * @param fullName the name shown on receipts and in support screens
 * @param email login identifier, unique across the platform
 * @param phone contact number, unique across the platform
 * @param password at least 8 characters; stored only as a BCrypt hash
 */
public record RegisterRequest(
        @NotBlank @Size(max = 120) String fullName,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(max = 20) @Pattern(regexp = "\\+?[0-9]{6,20}",
                message = "must be a phone number of 6 to 20 digits, optionally starting with +")
        String phone,
        @NotBlank @Size(min = 8, max = 72) String password) {
}
