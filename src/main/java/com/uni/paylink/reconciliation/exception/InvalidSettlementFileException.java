package com.uni.paylink.reconciliation.exception;

/** A settlement file is not valid CSV in the agreed header and row format. */
public class InvalidSettlementFileException extends RuntimeException {

    public InvalidSettlementFileException(String message) {
        super(message);
    }
}
