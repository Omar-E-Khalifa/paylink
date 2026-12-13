package com.uni.paylink.accounts.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Self-registration of a customer (US-01).
 *
 * @param fullName the name shown on receipts and in support screens
 * @param email login identifier, unique across the platform
 * @param phone optional contact number; unique when present
 * @param password at least 8 characters; stored only as a BCrypt hash
 */
public record RegisterRequest(
        @NotBlank @Size(max = 120) String fullName,
        @NotBlank @Email @Size(max = 254) String email,
        @Size(max = 20) String phone,
        @NotBlank @Size(min = 8, max = 72) String password) {
}
