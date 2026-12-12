package com.uni.paylink.wallet.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Agent cash top-up (US-04): the agent collected cash from a customer and credits that customer's
 * wallet. The customer is identified by user id; the agent is taken from the token, never from the
 * body.
 */
public record AgentTopUpRequest(
        @NotNull UUID customerId,
        @NotNull @DecimalMin(value = "0.01") BigDecimal amount,
        @Size(max = 120) String reason) {
}
