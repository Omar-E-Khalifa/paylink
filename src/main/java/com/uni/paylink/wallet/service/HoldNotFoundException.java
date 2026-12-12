package com.uni.paylink.wallet.service;

import java.util.UUID;

/** Thrown by capture or release when no hold exists for the payment. */
public class HoldNotFoundException extends WalletException {

    public HoldNotFoundException(UUID paymentId) {
        super("No hold found for payment " + paymentId);
    }
}
