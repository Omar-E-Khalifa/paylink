package com.uni.paylink.reconciliation.enums;

/** Why a settlement line or a reconciliation step became a discrepancy (US-25, HC-07). */
public enum DiffType {
    /** The settlement file says received, but PayLink's payment is Failed or Refunded. */
    SETTLED_BUT_FAILED,
    /** The settlement file lists a payment PayLink rejected before calling the biller. */
    SETTLED_BUT_REJECTED,
    /** The settlement file lists a payment PayLink still had in flight. */
    SETTLED_BUT_IN_FLIGHT,
    /** The file's amount differs from the payment's bill amount. */
    AMOUNT_MISMATCH,
    /** The file names a payment belonging to another biller. */
    BILLER_MISMATCH,
    /** The file names a reference PayLink never stored. */
    PAYMENT_NOT_FOUND,
    /** An unexpected error happened while applying one line; the run continued. */
    PROCESSING_ERROR
}
