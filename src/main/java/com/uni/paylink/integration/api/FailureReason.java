package com.uni.paylink.integration.api;

/** Unified failure reasons so SMS text is clear whichever biller refused (US-13). */
public enum FailureReason {
    INVALID_ACCOUNT("The account or meter number is invalid"),
    AMOUNT_EXCEEDS_BILL("The amount is higher than the bill"),
    BILL_ALREADY_PAID("The bill is already paid"),
    BILLER_REFUSED("The biller refused the payment"),
    BILLER_UNAVAILABLE("The biller is temporarily unavailable"),
    UNKNOWN_ERROR("Unexpected error from the biller");

    private final String message;
    FailureReason(String message) { this.message = message; }
    public String message() { return message; }
}
