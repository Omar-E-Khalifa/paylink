package com.uni.paylink.wallet.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * Simulated card top-up (US-04). The real PSP integration arrives in Sprint 2.
 *
 * <p>{@code reference} is the client's idempotency key: a retry of the same request must send the
 * same reference and is then credited once. Reusing it with another amount is a conflict. It is a
 * body field rather than an {@code Idempotency-Key} header so the value is visible in the OpenAPI
 * documentation and stored verbatim on the ledger row.
 */
public record TopUpRequest(
        @NotBlank @Size(max = 64) String reference,
        @NotNull @DecimalMin(value = "0.01") BigDecimal amount,
        @Size(max = 120) String reason) {
}
