package com.uni.paylink.fraud.exception;

/** US-27: an unblock was requested when the account had no active block to lift. */
public class AccountNotBlockedException extends RuntimeException {

    public AccountNotBlockedException(String message) {
        super(message);
    }
}
