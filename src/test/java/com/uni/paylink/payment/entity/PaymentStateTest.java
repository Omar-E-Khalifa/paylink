package com.uni.paylink.payment.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.uni.paylink.Money;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * State pattern: what a biller outcome does depends on the state the payment is in (brief 2.5).
 * Each test names the state, the outcome and the money action Payment Processing must take.
 */
class PaymentStateTest {

    private static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }

    private static Payment sent() {
        Payment p = Payment.initiate("PL-STATE", "key-1", UUID.randomUUID(), UUID.randomUUID(), null,
                UUID.randomUUID(), UUID.randomUUID(), "123456", egp("350.00"), egp("2.50"));
        p.transitionTo(PaymentStatus.FUNDS_HELD, TransitionSource.WALLET, "held");
        p.transitionTo(PaymentStatus.SENT_TO_BILLER, TransitionSource.SYSTEM, "sent");
        return p;
    }

    private static Payment unknown() {
        Payment p = sent();
        p.applyBillerOutcome(BillerOutcome.noAnswer(), TransitionSource.TIMEOUT);
        return p;
    }

    @Test
    void sentAndConfirmedCompletesAndCapturesTheHold() {
        Payment p = sent();

        assertEquals(OutcomeEffect.CAPTURE,
                p.applyBillerOutcome(BillerOutcome.confirmed("EC-1"), TransitionSource.BILLER_RESPONSE));
        assertEquals(PaymentStatus.COMPLETED, p.getStatus());
        assertEquals("EC-1", p.getBillerReference());
    }

    @Test
    void sentAndRefusedFailsWithTheBillerCodeAndReleasesTheHold() {
        Payment p = sent();

        assertEquals(OutcomeEffect.RELEASE, p.applyBillerOutcome(
                BillerOutcome.refused("AMOUNT_EXCEEDS_BILL", "The amount is higher than the bill"),
                TransitionSource.BILLER_RESPONSE));
        assertEquals(PaymentStatus.FAILED, p.getStatus());
        assertEquals("AMOUNT_EXCEEDS_BILL", p.getFailureCode());
    }

    @Test
    void sentWithoutAnAnswerBecomesUnknownAndKeepsTheHold() {
        Payment p = sent();

        assertEquals(OutcomeEffect.KEEP_HOLD,
                p.applyBillerOutcome(BillerOutcome.noAnswer(), TransitionSource.TIMEOUT));
        assertEquals(PaymentStatus.UNKNOWN, p.getStatus());
        assertNull(p.getFailureCode());
    }

    @Test
    void sentAndAcceptedWaitsForTheCallbackAndKeepsTheBillerReference() {
        Payment p = sent();

        assertEquals(OutcomeEffect.WAIT,
                p.applyBillerOutcome(BillerOutcome.accepted("TN500001"), TransitionSource.BILLER_RESPONSE));
        assertEquals(PaymentStatus.SENT_TO_BILLER, p.getStatus());
        assertEquals("TN500001", p.getBillerReference());
    }

    @Test
    void unknownIsSettledOnlyByAConfirmedAnswer() {
        Payment stillUnknown = unknown();
        assertEquals(OutcomeEffect.WAIT,
                stillUnknown.applyBillerOutcome(BillerOutcome.noAnswer(), TransitionSource.RETRY));
        assertEquals(PaymentStatus.UNKNOWN, stillUnknown.getStatus());

        Payment paid = unknown();
        assertEquals(OutcomeEffect.CAPTURE,
                paid.applyBillerOutcome(BillerOutcome.confirmed("EC-2"), TransitionSource.RETRY));
        assertEquals(PaymentStatus.COMPLETED, paid.getStatus());

        Payment refused = unknown();
        assertEquals(OutcomeEffect.RELEASE, refused.applyBillerOutcome(
                BillerOutcome.refused("INVALID_ACCOUNT", "The account or meter number is invalid"),
                TransitionSource.RETRY));
        assertEquals(PaymentStatus.FAILED, refused.getStatus());
    }

    @Test
    void aFinishedPaymentIgnoresEveryLaterOutcome() {
        Payment completed = sent();
        completed.applyBillerOutcome(BillerOutcome.confirmed("TN1"), TransitionSource.CALLBACK);
        int historySize = completed.getHistory().size();

        assertEquals(OutcomeEffect.IGNORED,
                completed.applyBillerOutcome(BillerOutcome.confirmed("TN1"), TransitionSource.CALLBACK));
        assertEquals(OutcomeEffect.IGNORED, completed.applyBillerOutcome(
                BillerOutcome.refused("BILLER_REFUSED", "late failure"), TransitionSource.CALLBACK));
        assertEquals(PaymentStatus.COMPLETED, completed.getStatus());
        assertEquals(historySize, completed.getHistory().size());

        Payment refunded = sent();
        refunded.applyBillerOutcome(BillerOutcome.refused("BILLER_REFUSED", "no"), TransitionSource.CALLBACK);
        refunded.markRefunded("Hold released");
        assertEquals(OutcomeEffect.IGNORED,
                refunded.applyBillerOutcome(BillerOutcome.confirmed("TN1"), TransitionSource.CALLBACK));
        assertEquals(PaymentStatus.REFUNDED, refunded.getStatus());
    }

    @Test
    void aPaymentThatWasNeverSentCannotTakeABillerOutcome() {
        Payment held = Payment.initiate("PL-HELD", "key-2", UUID.randomUUID(), UUID.randomUUID(), null,
                UUID.randomUUID(), UUID.randomUUID(), "123456", egp("10.00"), egp("2.50"));
        held.transitionTo(PaymentStatus.FUNDS_HELD, TransitionSource.WALLET, "held");

        assertThrows(IllegalStateException.class,
                () -> held.applyBillerOutcome(BillerOutcome.confirmed("X"), TransitionSource.BILLER_RESPONSE));
        assertEquals(PaymentStatus.FUNDS_HELD, held.getStatus());
    }

    @Test
    void refundIsOnlyPossibleAfterAFailure() {
        Payment p = unknown();

        assertThrows(RuntimeException.class, () -> p.markRefunded("never refund an unknown payment"));
        assertEquals(PaymentStatus.UNKNOWN, p.getStatus());
    }

    @Test
    void restoreKeepsEveryFieldAndTheVersion() {
        Payment original = unknown();
        original.scheduleRetry(original.getUpdatedAt().plusSeconds(60));

        Payment copy = Payment.restore(new PaymentSnapshot(original.getId(), original.getReference(),
                original.getIdempotencyKey(), original.getCustomerId(), original.getWalletId(),
                original.getAgentId(), original.getBillerId(), original.getServiceId(),
                original.getAccountIdentifier(), original.getBillAmount(), original.getFee(),
                original.getStatus(), original.getBillerReference(), original.getFailureCode(),
                original.getFailureMessage(), original.getSentAt(), original.getCompletedAt(),
                original.getNextRetryAt(), original.getRetryCount(), original.getCreatedAt(),
                original.getUpdatedAt(), 7L), original.getHistory());

        assertEquals(PaymentStatus.UNKNOWN, copy.getStatus());
        assertEquals(original.getNextRetryAt(), copy.getNextRetryAt());
        assertEquals(egp("352.50"), copy.getTotalAmount());
        assertEquals(7L, copy.getVersion());
        assertEquals(original.getHistory(), copy.getHistory());
        assertEquals(OutcomeEffect.CAPTURE,
                copy.applyBillerOutcome(BillerOutcome.confirmed("EC-3"), TransitionSource.RETRY));
    }
}
