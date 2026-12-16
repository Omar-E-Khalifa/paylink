package com.uni.paylink.accounts.service;

/** Base class of the accounts errors, so a controller can map them as one group. */
public abstract class AccountException extends RuntimeException {

    protected AccountException(String message) {
        super(message);
    }
}
