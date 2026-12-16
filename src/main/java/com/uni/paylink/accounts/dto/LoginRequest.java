package com.uni.paylink.accounts.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** Login with the e-mail used at registration. */
public record LoginRequest(
        @NotBlank @Email String email,
        @NotBlank String password) {
}
