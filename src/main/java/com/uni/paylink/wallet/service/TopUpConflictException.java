package com.uni.paylink.wallet.service;

/**
 * Thrown when a top-up reference is reused for a different wallet or amount.
 * Repeating the same top-up (same reference, wallet and amount) is a no-op, not an error.
 */
public class TopUpConflictException extends WalletException {

    public TopUpConflictException(String reference) {
        super("Top-up reference already used with other details: " + reference);
    }
}
