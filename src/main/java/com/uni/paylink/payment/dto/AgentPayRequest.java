package com.uni.paylink.payment.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * An agent pays a customer's bill from the customer's wallet (US-20). The agent is the token's
 * user; {@code confirmationCode} is the code the customer made for exactly this bill and amount.
 * Sending the same code again returns the first result, so the code is also the idempotency key.
 */
public record AgentPayRequest(
        @NotNull UUID customerId,
        @NotNull UUID serviceId,
        @NotNull Map<String, String> fields,
        @NotNull @DecimalMin("0.01") BigDecimal amount,
        @NotBlank @Pattern(regexp = "[0-9]{6}", message = "must be the 6-digit code from the customer")
        String confirmationCode) {
}
