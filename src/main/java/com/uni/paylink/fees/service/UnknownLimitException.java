package com.uni.paylink.fees.service;

/** No limit row for this verification level. */
public class UnknownLimitException extends RuntimeException {

    public UnknownLimitException(String verificationLevel) {
        super("No daily limit for verification level " + verificationLevel);
    }
}
