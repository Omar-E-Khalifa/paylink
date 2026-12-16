package com.uni.paylink.accounts.service;

/** Wrong e-mail or password, or a blocked account: one answer, so accounts cannot be enumerated. */
public class InvalidCredentialsException extends AccountException {

    public InvalidCredentialsException() {
        super("Invalid e-mail or password");
    }
}
