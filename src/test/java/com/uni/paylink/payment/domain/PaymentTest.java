package com.uni.paylink.payment.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaymentTest {

    private final UUID biller = UUID.randomUUID();

    private Payment newPayment() {
        return Payment.initiate("PL-0001", "key-1", UUID.randomUUID(), UUID.randomUUID(), null,
                biller, new BigDecimal("350.00"), new BigDecimal("2.50"));
    }

    @Test
    void totalIsBillAmountPlusFee() {
        assertEquals(new BigDecimal("352.50"), newPayment().getTotalAmount());
    }

    @Test
    void happyPathWritesOneHistoryEntryPerTransition() {
        Payment p = newPayment();
        p.transitionTo(PaymentStatus.FUNDS_HELD, TransitionSource.WALLET, "held");
        p.transitionTo(PaymentStatus.SENT_TO_BILLER, TransitionSource.SYSTEM, "sent");
        p.transitionTo(PaymentStatus.COMPLETED, TransitionSource.BILLER_RESPONSE, "paid");
        assertEquals(PaymentStatus.COMPLETED, p.getStatus());
        assertEquals(4, p.getHistory().size()); // initial + 3
    }

    @Test
    void illegalTransitionThrowsAndChangesNothing() {
        Payment p = newPayment();
        assertThrows(IllegalStateTransitionException.class,
                () -> p.transitionTo(PaymentStatus.COMPLETED, TransitionSource.SYSTEM, "skip"));
        assertEquals(PaymentStatus.INITIATED, p.getStatus());
        assertEquals(1, p.getHistory().size());
    }

    @Test
    void unknownCannotJumpToRefunded() {
        Payment p = newPayment();
        p.transitionTo(PaymentStatus.FUNDS_HELD, TransitionSource.WALLET, "held");
        p.transitionTo(PaymentStatus.SENT_TO_BILLER, TransitionSource.SYSTEM, "sent");
        p.transitionTo(PaymentStatus.UNKNOWN, TransitionSource.TIMEOUT, "timeout");
        assertThrows(IllegalStateTransitionException.class,
                () -> p.transitionTo(PaymentStatus.REFUNDED, TransitionSource.SYSTEM, "no"));
    }

    @Test
    void failedStoresReasonThenRefunded() {
        Payment p = newPayment();
        p.transitionTo(PaymentStatus.FUNDS_HELD, TransitionSource.WALLET, "held");
        p.transitionTo(PaymentStatus.SENT_TO_BILLER, TransitionSource.SYSTEM, "sent");
        p.transitionTo(PaymentStatus.FAILED, TransitionSource.BILLER_RESPONSE, "Amount exceeds bill");
        assertEquals("Amount exceeds bill", p.getFailureReason());
        p.transitionTo(PaymentStatus.REFUNDED, TransitionSource.WALLET, "hold released");
        assertTrue(p.getStatus().isFinal());
    }

    @Test
    void sameKeyDifferentAmountIsAConflict() {
        Payment p = newPayment();
        assertTrue(p.isSameRequestAs(biller, new BigDecimal("350")));
        assertThrows(DuplicateRequestConflictException.class,
                () -> p.assertSameRequestAs(biller, new BigDecimal("400.00")));
    }
}
