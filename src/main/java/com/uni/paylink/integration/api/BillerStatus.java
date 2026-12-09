package com.uni.paylink.integration.api;

/**
 * Unified biller outcome.
 * SUCCESS -> payment COMPLETED; FAILED -> FAILED; PENDING -> stay SENT_TO_BILLER (TopUpNet "accepted");
 * TIMEOUT -> UNKNOWN (never treated as failure).
 */
public enum BillerStatus { SUCCESS, FAILED, PENDING, TIMEOUT }
