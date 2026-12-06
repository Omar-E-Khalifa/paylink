package com.uni.paylink.wallet.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.uni.paylink.Money;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class WalletBalanceTest {

    private static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }

    @Test
    void totalIsAvailablePlusHeld() {
        assertEquals(egp("1000.00"), new WalletBalance(egp("647.50"), egp("352.50")).total());
    }

    @Test
    void emptyBalanceIsZero() {
        assertEquals(Money.ZERO, WalletBalance.EMPTY.available());
        assertEquals(Money.ZERO, WalletBalance.EMPTY.held());
    }

    @Test
    void rejectsNegativeBalances() {
        assertThrows(IllegalArgumentException.class, () -> new WalletBalance(egp("-0.01"), Money.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new WalletBalance(Money.ZERO, egp("-0.01")));
    }

    @Test
    void rejectsNulls() {
        assertThrows(NullPointerException.class, () -> new WalletBalance(null, Money.ZERO));
        assertThrows(NullPointerException.class, () -> new WalletBalance(Money.ZERO, null));
    }
}
