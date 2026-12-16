package com.uni.paylink.fees.strategy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.uni.paylink.Money;
import com.uni.paylink.fees.entity.FeeRule;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** The four pricing models of the brief, as pure unit tests (no database). */
class FeeStrategyTest {

    private static final FeeRule INTERNET =
            FeeRule.tiered("INTERNET", new BigDecimal("200.00"), new BigDecimal("2.00"),
                    new BigDecimal("4.00"));

    @Test
    void aFixedFeeDoesNotDependOnTheBillAmount() {
        FeeRule rule = FeeRule.fixed("ELECTRICITY", new BigDecimal("2.50"));
        FeeStrategy strategy = new FixedFeeStrategy();

        assertEquals(egp("2.50"), strategy.calculate(rule, egp("10.00")));
        assertEquals(egp("2.50"), strategy.calculate(rule, egp("350.00")));
    }

    @Test
    void aPercentageFeeUsesTheMinimumForSmallBills() {
        FeeRule rule = FeeRule.percentage("MOBILE", new BigDecimal("1.5"), new BigDecimal("1.00"));

        // 1.5% of 40.00 is 0.60, below the 1.00 minimum.
        assertEquals(egp("1.00"), new PercentageFeeStrategy().calculate(rule, egp("40.00")));
    }

    @Test
    void aPercentageFeeIsUsedWhenItIsAboveTheMinimum() {
        FeeRule rule = FeeRule.percentage("MOBILE", new BigDecimal("1.5"), new BigDecimal("1.00"));

        assertEquals(egp("1.50"), new PercentageFeeStrategy().calculate(rule, egp("100.00")));
    }

    @Test
    void theTieredFeeAtTheThresholdIsTheLowerFee() {
        assertEquals(egp("2.00"), new TieredFeeStrategy().calculate(INTERNET, egp("200.00")));
    }

    @Test
    void theTieredFeeJustAboveTheThresholdIsTheHigherFee() {
        assertEquals(egp("4.00"), new TieredFeeStrategy().calculate(INTERNET, egp("200.01")));
    }

    @Test
    void aPromotionDecoratorOverridesTheBaseFee() {
        FeeStrategy base = new FixedFeeStrategy();
        FeeRule rule = FeeRule.fixed("ELECTRICITY", new BigDecimal("2.50"));

        assertEquals(Money.ZERO,
                new PromotionFeeStrategy(base, Money.ZERO).calculate(rule, egp("350.00")));
    }

    private static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }
}
