package com.uni.paylink.fees.strategy;

import com.uni.paylink.Money;
import com.uni.paylink.fees.entity.FeeRule;
import com.uni.paylink.fees.entity.FeeStrategyType;
import org.springframework.stereotype.Component;

/**
 * Percentage of the bill with a floor: mobile is 1.5% and never less than 1.00.
 * The multiplication rounds once, HALF_UP, to two decimals (Money.percentage).
 */
@Component
public class PercentageFeeStrategy implements FeeStrategy {

    @Override
    public FeeStrategyType type() {
        return FeeStrategyType.PERCENTAGE;
    }

    @Override
    public Money calculate(FeeRule rule, Money amount) {
        Money percentageFee = amount.percentage(rule.getPercentage());
        Money minimum = new Money(rule.getMinFee());
        return percentageFee.isGreaterThan(minimum) ? percentageFee : minimum;
    }
}
