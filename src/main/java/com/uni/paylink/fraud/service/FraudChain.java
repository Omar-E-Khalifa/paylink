package com.uni.paylink.fraud.service;

import com.uni.paylink.FraudCheckService;
import com.uni.paylink.FraudCheckService.Command;
import java.util.Objects;

/** Entry point of the linked fraud rules; returns the first denial or allows the payment. */
public final class FraudChain {

    private final FraudRule first;

    public FraudChain(FraudRule first) {
        this.first = Objects.requireNonNull(first, "first");
    }

    public FraudCheckService.Decision validate(Command command) {
        return first.check(command);
    }
}
