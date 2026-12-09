package com.uni.paylink.payment.exception;

import com.uni.paylink.payment.entity.PaymentStatus;

public class IllegalStateTransitionException extends RuntimeException {
    private final PaymentStatus from;
    private final PaymentStatus to;

    public IllegalStateTransitionException(PaymentStatus from, PaymentStatus to) {
        super("Illegal payment transition: " + from + " -> " + to);
        this.from = from;
        this.to = to;
    }

    public PaymentStatus getFrom() { return from; }
    public PaymentStatus getTo() { return to; }
}
