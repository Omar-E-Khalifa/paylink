package com.uni.paylink.fees.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** New daily limit of one verification level (US-21). A negative or zero value is rejected. */
public record UpdateLimitRequest(
        @NotNull @DecimalMin(value = "0.01") BigDecimal dailyLimit) {
}
