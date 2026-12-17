package com.uni.paylink.payment.service;

import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Re-queries Unknown payments (FR-13, US-16): every few seconds it looks for payments whose
 * callback wait ran out (A-11) and Unknown payments whose next attempt is due, turns each into a
 * {@link PaymentCommand} and runs it. The 1, 5 and 15 minute schedule lives on the payment itself
 * ({@code next_retry_at}), so a restart loses nothing.
 */
@Component
public class UnknownPaymentRequeryJob {

    private static final Logger LOG = LoggerFactory.getLogger(UnknownPaymentRequeryJob.class);

    private final PaymentService payments;

    public UnknownPaymentRequeryJob(PaymentService payments) {
        this.payments = payments;
    }

    @Scheduled(fixedDelayString = "${paylink.payments.requery-poll-ms:15000}",
            initialDelayString = "${paylink.payments.requery-poll-ms:15000}")
    public void runScheduled() {
        runDue();
    }

    /** Runs every command that is due now and returns how many finished without an error. */
    public int runDue() {
        List<PaymentCommand> commands = new ArrayList<>();
        payments.waitingTooLong().forEach(reference -> commands.add(new StopWaitingForBiller(payments, reference)));
        payments.dueForRequery().forEach(reference -> commands.add(new RequeryUnknownPayment(payments, reference)));
        int done = 0;
        for (PaymentCommand command : commands) {
            try {
                command.execute();
                done++;
            } catch (RuntimeException failure) {
                LOG.warn("{} failed and is tried again on the next run: {}", command.describe(), failure.toString());
            }
        }
        return done;
    }
}
