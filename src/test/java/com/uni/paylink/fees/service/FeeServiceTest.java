package com.uni.paylink.fees.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.uni.paylink.Money;
import com.uni.paylink.fees.dto.FeeQuote;
import com.uni.paylink.fees.entity.FeePromotion;
import com.uni.paylink.fees.entity.FeeRule;
import com.uni.paylink.fees.repository.FeePromotionRepository;
import com.uni.paylink.fees.repository.FeeRuleRepository;
import com.uni.paylink.support.DatabaseTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/** The brief's fee table, read from the seeded {@code fee_rules} rows, plus the 40% commission. */
class FeeServiceTest extends DatabaseTest {

    @Autowired
    private FeeService fees;

    @Autowired
    private FeeRuleRepository rules;

    @Autowired
    private FeePromotionRepository promotions;

    @Test
    void electricityAndWaterAreFixedFees() {
        assertEquals(egp("2.50"), fees.quote("ELECTRICITY", egp("350.00")).fee());
        assertEquals(egp("2.50"), fees.quote("water", egp("80.00")).fee());
    }

    @Test
    void mobileIsOnePointFivePercentWithAMinimumOfOnePound() {
        FeeQuote smallBill = fees.quote("MOBILE", egp("40.00"));
        assertEquals(egp("1.00"), smallBill.fee());
        assertEquals(egp("0.40"), smallBill.agentCommission());

        FeeQuote normalBill = fees.quote("MOBILE", egp("100.00"));
        assertEquals(egp("1.50"), normalBill.fee());
        assertEquals(egp("0.60"), normalBill.agentCommission());
    }

    @Test
    void internetIsTwoPoundsUpToTwoHundredAndFourAboveIt() {
        assertEquals(egp("2.00"), fees.quote("INTERNET", egp("200.00")).fee());
        assertEquals(egp("4.00"), fees.quote("INTERNET", egp("200.01")).fee());
        assertEquals(egp("4.00"), fees.quote("INTERNET", egp("900.00")).fee());
    }

    @Test
    void anUnknownServiceHasNoFee() {
        assertThrows(UnknownServiceException.class, () -> fees.quote("GAS", egp("100.00")));
    }

    @Test
    @Transactional
    void anOpenPromotionWindowMakesTheServiceFree() {
        rules.save(FeeRule.fixed("PROMO_TEST", new BigDecimal("5.00")));
        Instant now = Instant.now();
        promotions.save(FeePromotion.campaign("PROMO_TEST",
                now.minus(1, ChronoUnit.HOURS), now.plus(1, ChronoUnit.HOURS), BigDecimal.ZERO));

        FeeQuote quote = fees.quote("PROMO_TEST", egp("100.00"));

        assertEquals(Money.ZERO, quote.fee());
        assertEquals(Money.ZERO, quote.agentCommission());
    }

    private static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }
}
