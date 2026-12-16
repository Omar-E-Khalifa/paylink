package com.uni.paylink.fees.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;

/**
 * New parameters of an existing fee rule (US-21). The service code comes from the path and cannot
 * be changed here: it is what payments look up, so renaming a service is a new rule.
 */
public record UpdateFeeRuleRequest(
        @NotBlank String strategy,
        @DecimalMin("0.00") BigDecimal fixedAmount,
        @DecimalMin("0.00") BigDecimal percentage,
        @DecimalMin("0.00") BigDecimal minFee,
        @DecimalMin("0.00") BigDecimal thresholdAmount,
        @DecimalMin("0.00") BigDecimal atOrBelowFee,
        @DecimalMin("0.00") BigDecimal aboveFee) {
}
