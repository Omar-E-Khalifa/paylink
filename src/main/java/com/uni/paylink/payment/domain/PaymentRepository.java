package com.uni.paylink.payment.domain;

import java.util.Optional;
import java.util.UUID;

/** Port implemented by the infrastructure layer (JPA). */
public interface PaymentRepository {
    Payment save(Payment payment);
    Optional<Payment> findById(UUID id);
    Optional<Payment> findByReference(String reference);
    Optional<Payment> findByIdempotencyKey(String idempotencyKey);
}
