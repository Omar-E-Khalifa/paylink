package com.uni.paylink.payment.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class PaymentStatusTest {

    @Test
    void allowedTransitionsMatchTheBriefExactly() {
        assertEquals(Set.of(PaymentStatus.FUNDS_HELD, PaymentStatus.REJECTED), PaymentStatus.INITIATED.allowedTargets());
        assertEquals(Set.of(PaymentStatus.SENT_TO_BILLER), PaymentStatus.FUNDS_HELD.allowedTargets());
        assertEquals(Set.of(PaymentStatus.COMPLETED, PaymentStatus.FAILED, PaymentStatus.UNKNOWN),
                PaymentStatus.SENT_TO_BILLER.allowedTargets());
        assertEquals(Set.of(PaymentStatus.COMPLETED, PaymentStatus.FAILED), PaymentStatus.UNKNOWN.allowedTargets());
        assertEquals(Set.of(PaymentStatus.REFUNDED), PaymentStatus.FAILED.allowedTargets());
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"COMPLETED", "REJECTED", "REFUNDED"})
    void finalStatesAcceptNoTransition(PaymentStatus finalState) {
        assertTrue(finalState.isFinal());
        for (PaymentStatus target : PaymentStatus.values()) {
            assertFalse(finalState.canTransitionTo(target));
        }
    }

    @Test
    void unknownIsNeverRefundedAutomatically() {
        assertFalse(PaymentStatus.UNKNOWN.canTransitionTo(PaymentStatus.REFUNDED));
    }

    @Test
    void dailyLimitCountsOnlyActiveOrCompleted() {
        assertTrue(PaymentStatus.COMPLETED.countsTowardDailyLimit());
        assertTrue(PaymentStatus.UNKNOWN.countsTowardDailyLimit());
        assertFalse(PaymentStatus.REJECTED.countsTowardDailyLimit());
        assertFalse(PaymentStatus.FAILED.countsTowardDailyLimit());
        assertFalse(PaymentStatus.REFUNDED.countsTowardDailyLimit());
    }
}
