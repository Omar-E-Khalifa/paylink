package com.uni.paylink.payment.exception;

/** The biller does not know the bill or account (US-09); nothing is created. */
public class BillNotFoundException extends RuntimeException {

    private final String code;

    public BillNotFoundException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
