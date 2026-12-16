package com.uni.paylink.payment.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Pay a bill from the wallet (US-10). The idempotency key travels in the {@code Idempotency-Key}
 * header, not here; the same key with the same body returns the first result (US-11).
 *
 * @param amount the bill amount in EGP, without the fee
 */
public record PayBillRequest(
        @NotNull UUID serviceId,
        @NotNull Map<String, String> fields,
        @NotNull @DecimalMin("0.01") BigDecimal amount) {
}
