package com.uni.paylink.payment.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Bill inquiry (US-09). {@code fields} are the service's inputs, e.g. {@code {"meterNumber":"123456"}}.
 * {@code amount} is optional for a biller that returns the bill, and needed for a top-up, where the
 * customer chooses it.
 */
public record BillInquiryRequest(
        @NotNull UUID serviceId,
        @NotNull Map<String, String> fields,
        @DecimalMin("0.01") BigDecimal amount) {
}
