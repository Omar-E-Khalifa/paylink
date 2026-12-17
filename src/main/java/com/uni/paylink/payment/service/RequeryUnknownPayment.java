package com.uni.paylink.payment.service;

/** Ask the biller again about one Unknown payment (FR-13). */
record RequeryUnknownPayment(PaymentService payments, String reference) implements PaymentCommand {

    @Override
    public String describe() {
        return "re-query of " + reference;
    }

    @Override
    public void execute() {
        payments.requery(reference);
    }
}
