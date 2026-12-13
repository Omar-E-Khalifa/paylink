package com.uni.paylink.accounts.service;

import java.util.UUID;

/** Only customers have a verification level in {@code users} (V1 CHECK). */
public class UpgradeNotAllowedException extends AccountException {

    public UpgradeNotAllowedException(UUID userId) {
        super("Account " + userId + " is not a customer and has no verification level");
    }
}
