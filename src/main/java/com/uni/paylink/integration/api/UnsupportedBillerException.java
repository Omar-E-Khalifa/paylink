package com.uni.paylink.integration.api;

public class UnsupportedBillerException extends RuntimeException {
    public UnsupportedBillerException(BillerCode code) {
        super("No adapter registered for biller " + code);
    }
}
