package com.uni.paylink.payment.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.Money;
import com.uni.paylink.integration.dto.FailureReason;
import com.uni.paylink.payment.exception.DuplicateRequestConflictException;
import com.uni.paylink.payment.exception.IllegalStateTransitionException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaymentTest {

    private static final String METER = "123456";

    private final UUID biller = UUID.randomUUID();
    private final UUID service = UUID.randomUUID();

    private static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }

    private Payment newPayment() {
        return Payment.initiate("PL-0001", "key-1", UUID.randomUUID(), UUID.randomUUID(), null,
                biller, service, METER, egp("350.00"), egp("2.50"));
    }

    private Payment sentPayment() {
        Payment p = newPayment();
        p.transitionTo(PaymentStatus.FUNDS_HELD, TransitionSource.WALLET, "held");
        p.transitionTo(PaymentStatus.SENT_TO_BILLER, TransitionSource.SYSTEM, "sent");
        return p;
    }

    private Payment unknownPayment() {
        Payment p = sentPayment();
        p.transitionTo(PaymentStatus.UNKNOWN, TransitionSource.TIMEOUT, "timeout");
        return p;
    }

    @Test
    void totalIsBillAmountPlusFee() {
        assertEquals(egp("352.50"), newPayment().getTotalAmount());
    }

    @Test
    void keepsServiceAndAccountIdentifier() {
        Payment p = newPayment();
        assertEquals(service, p.getServiceId());
        assertEquals(METER, p.getAccountIdentifier());
    }

    @Test
    void rejectsBlankAccountIdentifier() {
        assertThrows(IllegalArgumentException.class,
                () -> Payment.initiate("PL-0002", "key-2", UUID.randomUUID(), UUID.randomUUID(),
                        null, biller, service, " ", egp("350.00"), egp("2.50")));
    }

    @Test
    void happyPathWritesOneHistoryEntryPerTransition() {
        Payment p = sentPayment();
        p.transitionTo(PaymentStatus.COMPLETED, TransitionSource.BILLER_RESPONSE, "paid");
        assertEquals(PaymentStatus.COMPLETED, p.getStatus());
        assertEquals(4, p.getHistory().size());
    }

    @Test
    void recordsSentAtAndCompletedAt() {
        Payment p = newPayment();
        assertNull(p.getSentAt());
        p.transitionTo(PaymentStatus.FUNDS_HELD, TransitionSource.WALLET, "held");
        p.transitionTo(PaymentStatus.SENT_TO_BILLER, TransitionSource.SYSTEM, "sent");
        assertNotNull(p.getSentAt());
        assertNull(p.getCompletedAt());
        p.transitionTo(PaymentStatus.COMPLETED, TransitionSource.BILLER_RESPONSE, "paid");
        assertNotNull(p.getCompletedAt());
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
        Payment p = unknownPayment();
        assertThrows(IllegalStateTransitionException.class,
                () -> p.transitionTo(PaymentStatus.REFUNDED, TransitionSource.SYSTEM, "no"));
    }

    @Test
    void failedStoresStableCodeAndMessageThenRefunded() {
        Payment p = sentPayment();
        p.fail(PaymentStatus.FAILED, TransitionSource.BILLER_RESPONSE,
                FailureReason.AMOUNT_EXCEEDS_BILL);
        assertEquals("AMOUNT_EXCEEDS_BILL", p.getFailureCode());
        assertEquals(FailureReason.AMOUNT_EXCEEDS_BILL.message(), p.getFailureMessage());
        p.transitionTo(PaymentStatus.REFUNDED, TransitionSource.WALLET, "hold released");
        assertTrue(p.getStatus().isFinal());
    }

    @Test
    void rejectedStoresRuleCode() {
        Payment p = newPayment();
        p.fail(PaymentStatus.REJECTED, TransitionSource.FRAUD_CHECK,
                "DAILY_LIMIT_EXCEEDED", "Daily limit exceeded");
        assertEquals(PaymentStatus.REJECTED, p.getStatus());
        assertEquals("DAILY_LIMIT_EXCEEDED", p.getFailureCode());
    }

    @Test
    void failedAndRejectedCannotBeReachedWithoutACode() {
        Payment p = sentPayment();
        assertThrows(IllegalArgumentException.class,
                () -> p.transitionTo(PaymentStatus.FAILED, TransitionSource.SYSTEM, "x"));
        assertEquals(PaymentStatus.SENT_TO_BILLER, p.getStatus());
    }

    @Test
    void illegalFailureLeavesNoFailureCode() {
        Payment p = newPayment();
        assertThrows(IllegalStateTransitionException.class,
                () -> p.fail(PaymentStatus.FAILED, TransitionSource.SYSTEM, "X", "x"));
        assertNull(p.getFailureCode());
    }

    @Test
    void sameKeyWithSameBillIsTheSameRequest() {
        Payment p = newPayment();
        assertTrue(p.isSameRequestAs(biller, service, METER, egp("350")));
    }

    @Test
    void sameKeyDifferentAmountIsAConflict() {
        Payment p = newPayment();
        assertThrows(DuplicateRequestConflictException.class,
                () -> p.assertSameRequestAs(biller, service, METER, egp("400.00")));
    }

    @Test
    void sameBillerAndAmountButDifferentMeterIsADifferentRequest() {
        Payment p = newPayment();
        assertFalse(p.isSameRequestAs(biller, service, "999999", egp("350.00")));
        assertThrows(DuplicateRequestConflictException.class,
                () -> p.assertSameRequestAs(biller, service, "999999", egp("350.00")));
    }

    @Test
    void differentServiceIsADifferentRequest() {
        Payment p = newPayment();
        assertFalse(p.isSameRequestAs(biller, UUID.randomUUID(), METER, egp("350.00")));
    }

    @Test
    void retrySchedulingWorksOnlyInUnknown() {
        Payment p = sentPayment();
        assertThrows(IllegalStateException.class, () -> p.scheduleRetry(Instant.now()));
        assertThrows(IllegalStateException.class, p::registerRetryAttempt);
    }

    @Test
    void unknownKeepsRetryScheduleAndLeavingItClearsTheSchedule() {
        Payment p = unknownPayment();
        Instant due = Instant.now().plusSeconds(60);
        p.scheduleRetry(due);
        p.registerRetryAttempt();
        assertEquals(due, p.getNextRetryAt());
        assertEquals(1, p.getRetryCount());
        p.transitionTo(PaymentStatus.COMPLETED, TransitionSource.RETRY, "confirmed");
        assertNull(p.getNextRetryAt());
    }
}
