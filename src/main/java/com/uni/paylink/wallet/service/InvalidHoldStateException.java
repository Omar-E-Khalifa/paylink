package com.uni.paylink.wallet.service;

import java.util.UUID;

/**
 * Thrown when an operation contradicts what already happened to the hold of a payment:
 * capture after release, release after capture, or hold again with another wallet or amount.
 * Repeating the same operation is NOT an error; it is a no-op.
 */
public class InvalidHoldStateException extends WalletException {

    public InvalidHoldStateException(UUID paymentId, String message) {
        super("Payment " + paymentId + ": " + message);
    }
}
