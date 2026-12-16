package com.uni.paylink.fees.service;

/** The admin sent a limit that cannot be stored (null, zero or negative). */
public class InvalidLimitException extends RuntimeException {

    public InvalidLimitException(String message) {
        super(message);
    }
}
