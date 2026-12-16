package com.uni.paylink.fees.dto;

import com.uni.paylink.fees.entity.FeeRule;
import java.math.BigDecimal;

/**
 * Current configuration of one service, as the admin screen shows it. The strategy is a string for
 * the same reason as in the request: the entity enum stays module-private.
 */
public record FeeRuleView(
        String serviceCode,
        String strategy,
        BigDecimal fixedAmount,
        BigDecimal percentage,
        BigDecimal minFee,
        BigDecimal thresholdAmount,
        BigDecimal atOrBelowFee,
        BigDecimal aboveFee) {

    public static FeeRuleView of(FeeRule rule) {
        return new FeeRuleView(
                rule.getServiceCode(),
                rule.getStrategy().name(),
                rule.getFixedAmount(),
                rule.getPercentage(),
                rule.getMinFee(),
                rule.getThresholdAmount(),
                rule.getAtOrBelowFee(),
                rule.getAboveFee());
    }
}
