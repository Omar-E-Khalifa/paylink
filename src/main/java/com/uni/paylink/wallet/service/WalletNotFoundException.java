package com.uni.paylink.wallet.service;

import java.util.UUID;

public class WalletNotFoundException extends WalletException {

    public WalletNotFoundException(UUID walletId) {
        super("Wallet not found: " + walletId);
    }

    public static WalletNotFoundException forUser(UUID userId) {
        return new WalletNotFoundException("No wallet for user " + userId);
    }

    private WalletNotFoundException(String message) {
        super(message);
    }
}
