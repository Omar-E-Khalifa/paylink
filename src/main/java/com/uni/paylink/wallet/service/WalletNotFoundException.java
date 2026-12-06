package com.uni.paylink.wallet.service;

import java.util.UUID;

public class WalletNotFoundException extends WalletException {

    public WalletNotFoundException(UUID walletId) {
        super("Wallet not found: " + walletId);
    }
}
