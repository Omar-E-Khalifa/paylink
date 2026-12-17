package com.uni.paylink.payment.exception;

/** The biller could not be reached for an inquiry; no money was involved, so the customer may retry. */
public class BillerUnavailableException extends RuntimeException {

    public BillerUnavailableException(String billerCode) {
        super("Biller " + billerCode + " is temporarily unavailable, please try again later");
    }
}
