package com.uni.paylink.wallet.dto;

import com.uni.paylink.Money;

/** Both balances of a wallet, computed from its ledger. Neither can be negative. */
public record WalletBalance(Money available, Money held) {
}
