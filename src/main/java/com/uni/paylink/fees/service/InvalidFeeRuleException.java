package com.uni.paylink.fees.service;

/** The admin sent a fee rule that cannot be stored (unknown strategy or mixed parameters). */
public class InvalidFeeRuleException extends RuntimeException {

    public InvalidFeeRuleException(String message) {
        super(message);
    }
}
