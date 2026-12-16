package com.uni.paylink.fees.strategy;

import com.uni.paylink.Money;
import com.uni.paylink.fees.entity.FeeRule;
import com.uni.paylink.fees.entity.FeeStrategyType;

/**
 * Strategy of the fee calculation (Sprint 1, Member 1).
 *
 * <p>Adding a pricing model means a new implementation plus a new {@link FeeStrategyType} value;
 * the service does not change. Each implementation reads its parameters from the rule row.
 */
public interface FeeStrategy {

    /** The rule type this implementation handles. */
    FeeStrategyType type();

    /** Fee for a bill of {@code amount}, never negative. */
    Money calculate(FeeRule rule, Money amount);
}
