package com.uni.paylink.payment.exception;

/** No payment with this reference, or not one the caller may see (NFR-08). */
public class PaymentNotFoundException extends RuntimeException {

    public PaymentNotFoundException(String reference) {
        super("No payment found with reference " + reference);
    }
}
