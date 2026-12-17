package com.uni.paylink.payment.repository;

import com.uni.paylink.Money;
import com.uni.paylink.payment.entity.Payment;
import com.uni.paylink.payment.entity.PaymentStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port implemented by the infrastructure layer (JPA). */
public interface PaymentRepository {

    Payment save(Payment payment);

    Optional<Payment> findById(UUID id);

    Optional<Payment> findByReference(String reference);

    /** Idempotency keys are scoped per customer: UNIQUE (customer_id, idempotency_key). */
    Optional<Payment> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    /** For the Unknown re-query sweeper: payments whose retry is due. */
    List<Payment> findByStatusAndNextRetryAtBefore(PaymentStatus status, Instant now);

    /** For the same job: payments sent before {@code before} that are still waiting for an answer (A-11). */
    List<Payment> findByStatusAndSentAtBefore(PaymentStatus status, Instant before);

    /**
     * Daily-limit spend (FR-18): the totals (bill + fee, A-02) of the customer's payments created
     * since {@code since} whose status counts toward the limit (A-01). Zero when there are none.
     */
    Money sumDailyLimitTotalsSince(UUID customerId, Instant since);

    /** Velocity (FR-19): every payment attempt the customer started since {@code since} (A-05). */
    long countCreatedSince(UUID customerId, Instant since);

    /** All payments currently in one status, e.g. UNKNOWN for reconciliation (US-25). */
    List<Payment> findByStatus(PaymentStatus status);
}
