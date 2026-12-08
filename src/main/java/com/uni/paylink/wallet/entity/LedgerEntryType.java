package com.uni.paylink.wallet.entity;

import com.uni.paylink.Money;

/**
 * Every money movement is one ledger entry of one of these types.
 * The type alone decides how the entry changes the available and held balances,
 * so a balance can always be recomputed from the ledger (US-02, NFR-01).
 *
 * <p>The entry amount is always stored positive; the sign comes from this table.
 * The enum names are stored in ledger_entries.entry_type, so do not rename them
 * after the first migration.
 */
public enum LedgerEntryType {

    /** Money added by a confirmed top-up. Available +. */
    TOP_UP(1, 0),

    /** Payment total reserved before calling the biller. Available -, Held +. */
    HOLD(-1, 1),

    /** Biller confirmed: the hold becomes a final charge. Held -. */
    CAPTURE(0, -1),

    /** Payment failed: the hold goes back to the customer. Available +, Held -. */
    RELEASE(1, -1),

    // ---- Declared now so everyone agrees on the column values. Implemented in Sprint 2. ----

    /** Approved refund of a Completed payment (A-16). Available +. */
    REFUND_CREDIT(1, 0),

    /** Agent commission credited on a Completed payment. Available + (agent wallet). */
    COMMISSION_CREDIT(1, 0),

    /** Commission taken back when the payment is refunded (A-07). Available - (agent wallet). */
    COMMISSION_REVERSAL(-1, 0),

    /** Service fee credited to PayLink income on capture. Available + (PayLink wallet). */
    FEE_INCOME(1, 0),

    /**
     * Commission paid out of PayLink's income to the agent. Available - (PayLink wallet).
     * Always written together with COMMISSION_CREDIT of the same amount, so the commission
     * is paid from the fee and no money is created (rule L8).
     */
    COMMISSION_PAYOUT(-1, 0);

    private final int availableSign;
    private final int heldSign;

    LedgerEntryType(int availableSign, int heldSign) {
        this.availableSign = availableSign;
        this.heldSign = heldSign;
    }

    /** Change to the available balance caused by an entry of this type. */
    public Money availableDelta(Money amount) {
        return apply(availableSign, amount);
    }

    /** Change to the held balance caused by an entry of this type. */
    public Money heldDelta(Money amount) {
        return apply(heldSign, amount);
    }

    private static Money apply(int sign, Money amount) {
        if (sign == 0) {
            return Money.ZERO;
        }
        return sign > 0 ? amount : amount.negate();
    }
}
