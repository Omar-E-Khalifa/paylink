package com.uni.paylink.fraud.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Reason shown in the audit log when support/admin blocks a customer account (US-27). */
public record BlockAccountRequest(
        @NotBlank @Size(max = 500) String reason) {
}
