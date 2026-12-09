package com.uni.paylink.payment.domain;

import java.time.Instant;
import java.util.UUID;

/** Immutable record of one status change. fromStatus is null for the first entry. */
public record PaymentStatusHistory(
        UUID id,
        UUID paymentId,
        PaymentStatus fromStatus,
        PaymentStatus toStatus,
        TransitionSource source,
        String reason,
        Instant createdAt) {
}
