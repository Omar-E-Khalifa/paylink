package com.uni.paylink.payment.entity;

import static com.uni.paylink.payment.entity.PaymentStatus.COMPLETED;
import static com.uni.paylink.payment.entity.PaymentStatus.FAILED;
import static com.uni.paylink.payment.entity.PaymentStatus.FUNDS_HELD;
import static com.uni.paylink.payment.entity.PaymentStatus.INITIATED;
import static com.uni.paylink.payment.entity.PaymentStatus.REFUNDED;
import static com.uni.paylink.payment.entity.PaymentStatus.REJECTED;
import static com.uni.paylink.payment.entity.PaymentStatus.SENT_TO_BILLER;
import static com.uni.paylink.payment.entity.PaymentStatus.UNKNOWN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PaymentStatusTest {

    /** Brief section 2.5, row by row. Anything not listed here must be refused. */
    private static Map<PaymentStatus, Set<PaymentStatus>> briefTable() {
        Map<PaymentStatus, Set<PaymentStatus>> t = new EnumMap<>(PaymentStatus.class);
        t.put(INITIATED, EnumSet.of(FUNDS_HELD, REJECTED));
        t.put(FUNDS_HELD, EnumSet.of(SENT_TO_BILLER));
        t.put(SENT_TO_BILLER, EnumSet.of(COMPLETED, FAILED, UNKNOWN));
        t.put(UNKNOWN, EnumSet.of(COMPLETED, FAILED));
        t.put(FAILED, EnumSet.of(REFUNDED));
        t.put(COMPLETED, EnumSet.noneOf(PaymentStatus.class));
        t.put(REJECTED, EnumSet.noneOf(PaymentStatus.class));
        t.put(REFUNDED, EnumSet.noneOf(PaymentStatus.class));
        return t;
    }

    @Test
    void allowedTransitionsMatchTheBriefExactly() {
        Map<PaymentStatus, Set<PaymentStatus>> brief = briefTable();
        assertEquals(EnumSet.allOf(PaymentStatus.class), brief.keySet(), "every state is covered");
        for (PaymentStatus from : PaymentStatus.values()) {
            for (PaymentStatus to : PaymentStatus.values()) {
                assertEquals(brief.get(from).contains(to), from.canTransitionTo(to),
                        from + " -> " + to);
            }
            assertEquals(brief.get(from), from.allowedTargets(), "targets of " + from);
        }
    }

    @Test
    void unknownIsNeverRefundedAutomatically() {
        assertFalse(UNKNOWN.canTransitionTo(REFUNDED));
    }

    @Test
    void onlyCompletedRejectedAndRefundedAreFinal() {
        for (PaymentStatus s : PaymentStatus.values()) {
            boolean expected = s == COMPLETED || s == REJECTED || s == REFUNDED;
            assertEquals(expected, s.isFinal(), s.name());
        }
    }
}
