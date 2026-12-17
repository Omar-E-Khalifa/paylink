package com.uni.paylink.payment.entity;

/** What Payment Processing must do with the held money after a biller outcome was applied. */
public enum OutcomeEffect {
    /** The payment completed: turn the hold into a charge and book the fee. */
    CAPTURE,
    /** The payment failed: release the hold, then mark the payment refunded. */
    RELEASE,
    /** The payment became Unknown: keep the hold and schedule a re-query. */
    KEEP_HOLD,
    /** Nothing is decided yet: keep waiting for the biller. */
    WAIT,
    /** The payment was already finished; the outcome is a duplicate or arrived too late. */
    IGNORED
}
