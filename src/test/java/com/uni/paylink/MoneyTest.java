package com.uni.paylink;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyTest {
    @Test
    void addsWithoutFloatingPointErrors() {
        Money a = new Money(new BigDecimal("0.10"));
        Money b = new Money(new BigDecimal("0.20"));
        assertEquals(new BigDecimal("0.30"), a.add(b).amount());
    }

    @Test
    void roundsToTwoDecimalsHalfUp() {
        assertEquals(new BigDecimal("1.01"), new Money(new BigDecimal("1.005")).amount());
    }

    @Test
    void subtractAndNegateAreExact() {
        Money a = new Money(new BigDecimal("0.30"));
        Money b = new Money(new BigDecimal("0.10"));
        assertEquals(new Money(new BigDecimal("0.20")), a.subtract(b));
        assertEquals(new Money(new BigDecimal("-0.30")), a.negate());
    }

    @Test
    void comparesByValueNotByScale() {
        Money a = new Money(new BigDecimal("5"));
        Money b = new Money(new BigDecimal("5.00"));
        assertEquals(a, b);
        assertTrue(new Money(new BigDecimal("5.01")).isGreaterThan(a));
        assertFalse(a.isGreaterThan(b));
    }

    @Test
    void signHelpers() {
        assertTrue(new Money(new BigDecimal("0.01")).isPositive());
        assertTrue(new Money(new BigDecimal("-0.01")).isNegative());
        assertTrue(Money.ZERO.isZero());
    }

    @Test
    void rejectsNullAmount() {
        assertThrows(NullPointerException.class, () -> new Money(null));
    }

    @Test
    void percentageRoundsHalfUpOnce() {
        // 33.33 * 1.5% = 0.49995 -> 0.50
        assertEquals(new Money(new BigDecimal("0.50")), new Money(new BigDecimal("33.33")).percentage(new BigDecimal("1.5")));
        // 40% of a 2.50 fee is the 1.00 agent commission
        assertEquals(new Money(new BigDecimal("1.00")), new Money(new BigDecimal("2.50")).percentage(new BigDecimal("40")));
    }

    @Test
    void multiplyKeepsTwoDecimals() {
        assertEquals(new BigDecimal("7.50"), new Money(new BigDecimal("2.50")).multiply(new BigDecimal("3")).amount());
    }
}
