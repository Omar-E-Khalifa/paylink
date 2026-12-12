package com.uni.paylink.wallet.service;

/** Base class of all wallet errors, so callers can catch them as one group. */
public abstract class WalletException extends RuntimeException {

    protected WalletException(String message) {
        super(message);
    }
}
