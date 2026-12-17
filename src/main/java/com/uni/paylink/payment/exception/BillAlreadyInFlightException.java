package com.uni.paylink.payment.exception;

/** Another payment of the same bill is still in progress (ADR-0003, ux_payments_one_inflight_bill). */
public class BillAlreadyInFlightException extends RuntimeException {

    public BillAlreadyInFlightException(String accountIdentifier) {
        super("A payment for " + accountIdentifier + " is already in progress");
    }
}
