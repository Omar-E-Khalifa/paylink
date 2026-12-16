package com.uni.paylink.fees.strategy;

import com.uni.paylink.Money;
import com.uni.paylink.fees.entity.FeeRule;
import com.uni.paylink.fees.entity.FeeStrategyType;
import org.springframework.stereotype.Component;

/**
 * Two flat amounts split at a threshold: internet costs 2.00 up to 200.00 and 4.00 above it.
 * "Up to" includes the threshold itself.
 */
@Component
public class TieredFeeStrategy implements FeeStrategy {

    @Override
    public FeeStrategyType type() {
        return FeeStrategyType.TIERED;
    }

    @Override
    public Money calculate(FeeRule rule, Money amount) {
        Money threshold = new Money(rule.getThresholdAmount());
        return amount.compareTo(threshold) <= 0
                ? new Money(rule.getAtOrBelowFee())
                : new Money(rule.getAboveFee());
    }
}
