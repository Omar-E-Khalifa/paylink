package com.uni.paylink.fees.strategy;

import com.uni.paylink.Money;
import com.uni.paylink.fees.entity.FeeRule;
import com.uni.paylink.fees.entity.FeeStrategyType;

/**
 * Promotion decorator: while a promotion window is open the service is priced at the window's
 * override (0.00 in the brief's campaign). Outside the window the service uses the wrapped
 * strategy directly, so this class is never applied then.
 *
 * <p>Decorating rather than replacing keeps the base rule intact, which is what a promotion is:
 * a temporary override of the normal pricing, not a new pricing model.
 */
public class PromotionFeeStrategy implements FeeStrategy {

    private final FeeStrategy delegate;
    private final Money override;

    public PromotionFeeStrategy(FeeStrategy delegate, Money override) {
        this.delegate = delegate;
        this.override = override;
    }

    @Override
    public FeeStrategyType type() {
        return delegate.type();
    }

    @Override
    public Money calculate(FeeRule rule, Money amount) {
        return override;
    }
}
