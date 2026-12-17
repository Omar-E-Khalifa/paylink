package com.uni.paylink.payment.service;

/** Treat a payment whose callback never came as Unknown, so it is re-queried (A-11). */
record StopWaitingForBiller(PaymentService payments, String reference) implements PaymentCommand {

    @Override
    public String describe() {
        return "end of the callback wait for " + reference;
    }

    @Override
    public void execute() {
        payments.stopWaiting(reference);
    }
}
