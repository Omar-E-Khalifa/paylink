// Placeholder: keeps the pipeline's test stage meaningful. To be replaced or moved in Phase 2.


package com.uni.paylink;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record Money(BigDecimal amount) {
    public Money {
        amount = amount.setScale(2, RoundingMode.HALF_UP);
    }

    public Money add(Money other) {
        return new Money(amount.add(other.amount));
    }
}