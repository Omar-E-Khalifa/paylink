package com.uni.paylink.wallet.dto;

import com.uni.paylink.Money;
import java.util.Objects;

/** Both balances of a wallet, computed from its ledger. Neither can be negative (rule L6). */
public record WalletBalance(Money available, Money held) {

    public static final WalletBalance EMPTY = new WalletBalance(Money.ZERO, Money.ZERO);

    public WalletBalance {
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(held, "held");
        if (available.isNegative() || held.isNegative()) {
            throw new IllegalArgumentException("Balances can never be negative");
        }
    }

    /** available + held: all the money the customer owns in this wallet. */
    public Money total() {
        return available.add(held);
    }
}
