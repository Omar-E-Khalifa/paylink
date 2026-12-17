package com.uni.paylink.payment.exception;

/** A field is missing or badly formatted, or the amount is outside the service range (US-07, US-10). */
public class InvalidBillRequestException extends RuntimeException {

    private final String field;

    public InvalidBillRequestException(String field, String message) {
        super(field + " " + message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
