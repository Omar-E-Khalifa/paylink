package com.uni.paylink.fraud.exception;

/** US-27: a block was requested for an account that is not a customer or with invalid data. */
public class InvalidAccountBlockException extends RuntimeException {

    public InvalidAccountBlockException(String message) {
        super(message);
    }
}
