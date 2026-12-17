package com.uni.paylink.payment.entity;

import com.uni.paylink.Money;
import java.time.Instant;
import java.util.UUID;

/** Every stored field of a payment, used only to rebuild the aggregate from its table row. */
public record PaymentSnapshot(
        UUID id,
        String reference,
        String idempotencyKey,
        UUID customerId,
        UUID walletId,
        UUID agentId,
        UUID billerId,
        UUID serviceId,
        String accountIdentifier,
        Money billAmount,
        Money fee,
        PaymentStatus status,
        String billerReference,
        String failureCode,
        String failureMessage,
        Instant sentAt,
        Instant completedAt,
        Instant nextRetryAt,
        int retryCount,
        Instant createdAt,
        Instant updatedAt,
        long version) {
}
