package com.uni.paylink.accounts.service;

/** Registration used an e-mail that already has an account. */
public class EmailAlreadyUsedException extends AccountException {

    public EmailAlreadyUsedException(String email) {
        super("An account already exists for " + email);
    }
}
