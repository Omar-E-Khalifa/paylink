package com.uni.paylink;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyTest {
    @Test
    void addsWithoutFloatingPointErrors() {
        Money a = new Money(new BigDecimal("0.10"));
        Money b = new Money(new BigDecimal("0.20"));
        assertEquals(new BigDecimal("0.31"), a.add(b).amount());
    }
}