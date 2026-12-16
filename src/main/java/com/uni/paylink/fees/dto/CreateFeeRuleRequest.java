package com.uni.paylink.fees.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * New fee rule (US-21). The strategy is a string so the request does not publish the module's
 * entity enum; {@code FeeAdminService} turns it into the strategy type and rejects unknowns.
 *
 * <p>Only the fields of the chosen strategy may be sent; the service rejects a mixed shape before
 * the database CHECK has to.
 */
public record CreateFeeRuleRequest(
        @NotBlank @Size(max = 60) String serviceCode,
        @NotBlank String strategy,
        @DecimalMin("0.00") BigDecimal fixedAmount,
        @DecimalMin("0.00") BigDecimal percentage,
        @DecimalMin("0.00") BigDecimal minFee,
        @DecimalMin("0.00") BigDecimal thresholdAmount,
        @DecimalMin("0.00") BigDecimal atOrBelowFee,
        @DecimalMin("0.00") BigDecimal aboveFee) {
}
