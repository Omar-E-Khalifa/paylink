package com.uni.paylink.fraud.exception;

/** US-27: a support/admin block was requested while the account already had an active block. */
public class AccountAlreadyBlockedException extends RuntimeException {

    public AccountAlreadyBlockedException(String message) {
        super(message);
    }
}
