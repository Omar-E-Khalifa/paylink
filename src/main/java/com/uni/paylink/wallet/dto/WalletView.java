package com.uni.paylink.wallet.dto;

import com.uni.paylink.Money;
import java.util.UUID;

/** Wallet id and both balances, for the {@code /api/wallets/me} answer. */
public record WalletView(UUID walletId, Money available, Money held) {
}
