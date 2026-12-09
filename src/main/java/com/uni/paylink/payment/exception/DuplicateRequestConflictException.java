package com.uni.paylink.payment.exception;

/** Same idempotency key, different request content (US-11, decision A-18). */
public class DuplicateRequestConflictException extends RuntimeException {
    public DuplicateRequestConflictException(String idempotencyKey) {
        super("Idempotency key already used with a different request: " + idempotencyKey);
    }
}
