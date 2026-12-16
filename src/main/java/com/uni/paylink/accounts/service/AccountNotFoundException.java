package com.uni.paylink.accounts.service;

import java.util.UUID;

/** No account with this id. */
public class AccountNotFoundException extends AccountException {

    public AccountNotFoundException(UUID userId) {
        super("No account " + userId);
    }
}
