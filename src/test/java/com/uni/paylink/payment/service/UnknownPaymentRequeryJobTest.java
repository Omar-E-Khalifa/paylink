package com.uni.paylink.payment.service;

import static com.uni.paylink.payment.service.PaymentFixture.egp;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.FailureReason;
import com.uni.paylink.payment.dto.PaymentView;
import com.uni.paylink.payment.entity.Payment;
import com.uni.paylink.payment.entity.PaymentStatus;
import com.uni.paylink.payment.entity.PaymentStatusHistory;
import com.uni.paylink.payment.entity.TransitionSource;
import com.uni.paylink.wallet.dto.WalletBalance;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The Unknown re-query (FR-13, US-16, HC-02): asked again after 1, 5 and 15 minutes, settled only
 * by a definite answer, then left held for reconciliation. Minutes pass on a test clock.
 */
class UnknownPaymentRequeryJobTest {

    private final PaymentFixture f = new PaymentFixture();

    private PaymentView unknownElectricityPayment() {
        f.electroCo.payResults.add(BillerResult.timeout());
        PaymentView unknown = f.payElectricity("key-slow", "123456", "350.00");
        assertEquals("UNKNOWN", unknown.status());
        return unknown;
    }

    private WalletBalance balance() {
        return f.wallet.getBalance(f.wallet.getWalletId(f.customer));
    }

    @Test
    void anUnknownPaymentIsAskedAgainAfterOneMinuteAndCompletesWhenTheBillerConfirms() {
        PaymentView unknown = unknownElectricityPayment();
        f.electroCo.statusResult = BillerResult.success("EC-LATE-1");

        f.clock.advance(Duration.ofSeconds(50));
        f.job.runDue();
        assertEquals(0, f.electroCo.statusCalls.get(), "not due before one minute");

        f.clock.advance(Duration.ofSeconds(11));
        f.job.runDue();

        Payment paid = f.stored(unknown.reference());
        assertEquals(PaymentStatus.COMPLETED, paid.getStatus());
        assertEquals("EC-LATE-1", paid.getBillerReference());
        assertEquals(new WalletBalance(egp("647.50"), egp("0.00")), balance());
        PaymentStatusHistory last = paid.getHistory().get(paid.getHistory().size() - 1);
        assertEquals(TransitionSource.RETRY, last.source());
        assertEquals(1, f.events.size());
    }

    @Test
    void itAsksAtOneFiveAndFifteenMinutesThenWaitsForReconciliationWithTheMoneyHeld() {
        PaymentView unknown = unknownElectricityPayment();
        f.electroCo.statusResult = BillerResult.pending(null);

        f.minutesPass(1);
        f.job.runDue();
        assertEquals(1, f.electroCo.statusCalls.get());
        f.minutesPass(3);
        f.job.runDue();
        assertEquals(1, f.electroCo.statusCalls.get(), "the second question is at 5 minutes, not 4");
        f.minutesPass(1);
        f.job.runDue();
        assertEquals(2, f.electroCo.statusCalls.get());
        f.minutesPass(10);
        f.job.runDue();
        assertEquals(3, f.electroCo.statusCalls.get());
        f.minutesPass(120);
        f.job.runDue();

        assertEquals(3, f.electroCo.statusCalls.get(), "three attempts, then reconciliation decides");
        Payment waiting = f.stored(unknown.reference());
        assertEquals(PaymentStatus.UNKNOWN, waiting.getStatus());
        assertEquals(3, waiting.getRetryCount());
        assertNull(waiting.getNextRetryAt());
        assertEquals(new WalletBalance(egp("647.50"), egp("352.50")), balance());
        assertTrue(f.wallet.releases.isEmpty(), "an Unknown payment is never refunded on a guess");
    }

    @Test
    void aRefusalFoundByTheRequeryRefundsTheCustomer() {
        PaymentView unknown = unknownElectricityPayment();
        f.electroCo.statusResult = BillerResult.failed(FailureReason.BILLER_REFUSED, "EC_PAYMENT_REFUSED");

        f.minutesPass(1);
        f.job.runDue();

        Payment refunded = f.stored(unknown.reference());
        assertEquals(PaymentStatus.REFUNDED, refunded.getStatus());
        assertEquals("BILLER_REFUSED", refunded.getFailureCode());
        assertEquals(new WalletBalance(egp("1000.00"), egp("0.00")), balance());
    }

    @Test
    void anErrorWhileAskingCountsAsAnAttemptAndChangesNothingElse() {
        PaymentView unknown = unknownElectricityPayment();
        f.electroCo.statusFailure = new IllegalStateException("connection refused");

        f.minutesPass(1);
        f.job.runDue();

        Payment still = f.stored(unknown.reference());
        assertEquals(PaymentStatus.UNKNOWN, still.getStatus());
        assertEquals(1, still.getRetryCount());
        assertTrue(f.wallet.releases.isEmpty() && f.wallet.captures.isEmpty());
    }

    @Test
    void aTopUpWhoseCallbackNeverComesBecomesUnknownAndIsAskedAgain() {
        f.topUpNet.payResults.add(BillerResult.pending("TN700001"));
        PaymentView accepted = f.topUp("key-tn", "01012345678", "50.00");
        assertEquals("SENT_TO_BILLER", accepted.status());

        f.minutesPass(4);
        f.job.runDue();
        assertEquals(PaymentStatus.SENT_TO_BILLER, f.stored(accepted.reference()).getStatus());

        f.minutesPass(2);
        f.job.runDue();
        Payment unknown = f.stored(accepted.reference());
        assertEquals(PaymentStatus.UNKNOWN, unknown.getStatus(), "A-11: no callback means Unknown");
        assertEquals(new WalletBalance(egp("949.00"), egp("51.00")), balance());

        f.topUpNet.statusResult = BillerResult.success("TN700001");
        f.minutesPass(1);
        f.job.runDue();
        assertEquals(PaymentStatus.COMPLETED, f.stored(accepted.reference()).getStatus());
    }

    @Test
    void oneBrokenPaymentDoesNotStopTheOthers() {
        f.electroCo.payResults.add(BillerResult.timeout());
        f.electroCo.payResults.add(BillerResult.timeout());
        PaymentView broken = f.payElectricity("key-1", "111111", "100.00");
        PaymentView fine = f.payElectricity("key-2", "222222", "100.00");
        f.wallet.failingCaptures.add(broken.id());
        f.electroCo.statusResult = BillerResult.success("EC-OK");

        f.minutesPass(1);
        int done = f.job.runDue();

        assertEquals(PaymentStatus.UNKNOWN, f.stored(broken.reference()).getStatus());
        assertEquals(PaymentStatus.COMPLETED, f.stored(fine.reference()).getStatus());
        assertEquals(1, done);
    }

    @Test
    void aPaymentSettledByACallbackIsNotAskedAgain() {
        PaymentView unknown = unknownElectricityPayment();
        f.electroCo.statusResult = BillerResult.success("EC-CB");
        f.service.onBillerResult(unknown.reference(), BillerResult.success("EC-CB"));
        int callsAfterCallback = f.electroCo.statusCalls.get();

        f.minutesPass(30);
        f.job.runDue();

        assertEquals(callsAfterCallback, f.electroCo.statusCalls.get());
        assertEquals(List.of(unknown.id()), List.copyOf(f.wallet.captures.keySet()));
    }
}
