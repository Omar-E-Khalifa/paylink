package com.uni.paylink.fees.entity;

/** Which calculation a {@code fee_rules} row uses. Stored in the database, so do not rename. */
public enum FeeStrategyType {

    /** A flat amount per payment (electricity, water). */
    FIXED,

    /** A percentage of the bill, with a minimum (mobile). */
    PERCENTAGE,

    /** Two flat amounts split at a threshold (internet: 2.00 up to 200, 4.00 above). */
    TIERED
}
