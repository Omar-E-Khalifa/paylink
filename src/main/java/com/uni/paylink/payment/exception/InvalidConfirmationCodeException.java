package com.uni.paylink.payment.exception;

/** The agent's code is not the customer's code for this bill and amount, or it expired (US-20). */
public class InvalidConfirmationCodeException extends RuntimeException {

    public InvalidConfirmationCodeException() {
        super("The confirmation code is wrong or expired; ask the customer for a new one");
    }
}
