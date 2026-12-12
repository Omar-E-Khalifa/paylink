package com.uni.paylink.wallet.service;

import java.util.UUID;

/** Thrown by hold when the available balance does not cover the amount. Nothing is changed. */
public class InsufficientFundsException extends WalletException {

    public InsufficientFundsException(UUID walletId) {
        super("Insufficient available balance in wallet " + walletId);
    }
}
