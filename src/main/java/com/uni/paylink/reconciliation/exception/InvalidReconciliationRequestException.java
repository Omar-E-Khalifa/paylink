package com.uni.paylink.reconciliation.exception;

/** A reconciliation request is missing a valid biller code or settlement file. */
public class InvalidReconciliationRequestException extends RuntimeException {

    public InvalidReconciliationRequestException(String message) {
        super(message);
    }
}
