package com.uni.paylink.catalog.exception;

/** US-08: a biller was addressed that is not in the catalog. */
public class UnknownBillerException extends RuntimeException {

    public UnknownBillerException(String message) {
        super(message);
    }
}
