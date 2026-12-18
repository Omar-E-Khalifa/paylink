package com.uni.paylink.reconciliation.enums;

/** What reconciliation did with one settlement line (V2_10). */
public enum MatchResult {
    /** The payment was already Completed and the amount matched. */
    MATCHED,
    /** An Unknown payment was listed as received, so its hold was captured. */
    CAPTURED_UNKNOWN,
    /** Reconciliation recorded a difference for support to review. */
    DISCREPANCY
}
