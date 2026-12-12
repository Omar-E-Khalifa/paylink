// Shared money value object. Always exact decimal, always 2 decimal places (NFR-02).
// Sprint 0 (Member 1): added ZERO, subtract, negate, multiply, percentage and comparison helpers needed by the wallet.

package com.uni.paylink;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

public record Money(BigDecimal amount) implements Comparable<Money> {
    public static final Money ZERO = new Money(BigDecimal.ZERO);

    public Money {
        Objects.requireNonNull(amount, "amount");
        amount = amount.setScale(2, RoundingMode.HALF_UP);
    }

    public Money add(Money other) {
        return new Money(amount.add(other.amount));
    }

    public Money subtract(Money other) {
        return new Money(amount.subtract(other.amount));
    }

    /** Multiplies by a factor and rounds once, HALF_UP, to 2 decimals. */
    public Money multiply(BigDecimal factor) {
        return new Money(amount.multiply(factor));
    }

    /** percent = 1.5 means 1.5%. Rounds once, HALF_UP, to 2 decimals (A-09, 40% commission). */
    public Money percentage(BigDecimal percent) {
        return multiply(percent.movePointLeft(2));
    }

    public Money negate() {
        return new Money(amount.negate());
    }

    public boolean isPositive() {
        return amount.signum() > 0;
    }

    public boolean isNegative() {
        return amount.signum() < 0;
    }

    public boolean isZero() {
        return amount.signum() == 0;
    }

    public boolean isGreaterThan(Money other) {
        return compareTo(other) > 0;
    }

    @Override
    public int compareTo(Money other) {
        return amount.compareTo(other.amount);
    }
}
