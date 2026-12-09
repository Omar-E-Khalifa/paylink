package com.uni.paylink.payment.domain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Payment life cycle (Brief section 2.5). The ONLY place where allowed transitions are defined. */
public enum PaymentStatus {
    INITIATED, FUNDS_HELD, SENT_TO_BILLER, COMPLETED, FAILED, UNKNOWN, REJECTED, REFUNDED;

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED = new EnumMap<>(PaymentStatus.class);

    static {
        ALLOWED.put(INITIATED,      EnumSet.of(FUNDS_HELD, REJECTED));
        ALLOWED.put(FUNDS_HELD,     EnumSet.of(SENT_TO_BILLER));
        ALLOWED.put(SENT_TO_BILLER, EnumSet.of(COMPLETED, FAILED, UNKNOWN));
        ALLOWED.put(UNKNOWN,        EnumSet.of(COMPLETED, FAILED));   // never REFUNDED directly
        ALLOWED.put(FAILED,         EnumSet.of(REFUNDED));
        ALLOWED.put(COMPLETED,      EnumSet.noneOf(PaymentStatus.class)); // final
        ALLOWED.put(REJECTED,       EnumSet.noneOf(PaymentStatus.class)); // final
        ALLOWED.put(REFUNDED,       EnumSet.noneOf(PaymentStatus.class)); // final
    }

    public boolean canTransitionTo(PaymentStatus target) {
        return ALLOWED.get(this).contains(target);
    }

    public Set<PaymentStatus> allowedTargets() {
        return EnumSet.copyOf(ALLOWED.get(this).isEmpty() ? EnumSet.noneOf(PaymentStatus.class) : ALLOWED.get(this));
    }

    public boolean isFinal() {
        return ALLOWED.get(this).isEmpty();
    }

    /** Money is still reserved in the wallet while the payment is in one of these states. */
    public boolean holdsFunds() {
        return this == FUNDS_HELD || this == SENT_TO_BILLER || this == UNKNOWN;
    }

    /** Counts toward the daily limit (decision A-01). */
    public boolean countsTowardDailyLimit() {
        return this == FUNDS_HELD || this == SENT_TO_BILLER || this == UNKNOWN || this == COMPLETED;
    }
}
