package com.uni.paylink.payment.repository;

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
}
