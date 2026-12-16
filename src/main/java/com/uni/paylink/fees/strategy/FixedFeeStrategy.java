package com.uni.paylink.fees.strategy;

import com.uni.paylink.Money;
import com.uni.paylink.fees.entity.FeeRule;
import com.uni.paylink.fees.entity.FeeStrategyType;
import org.springframework.stereotype.Component;

/** Flat fee: electricity 2.50, water 2.50. */
@Component
public class FixedFeeStrategy implements FeeStrategy {

    @Override
    public FeeStrategyType type() {
        return FeeStrategyType.FIXED;
    }

    @Override
    public Money calculate(FeeRule rule, Money amount) {
        return new Money(rule.getFixedAmount());
    }
}
