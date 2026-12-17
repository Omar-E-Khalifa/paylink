package com.uni.paylink.payment.exception;

import java.time.Instant;

/** Too many wrong confirmation codes from one agent; guessing a 6-digit code must not pay. */
public class AgentTemporarilyLockedException extends RuntimeException {

    public AgentTemporarilyLockedException(Instant until) {
        super("Too many wrong confirmation codes; agent payments are blocked until " + until);
    }
}
