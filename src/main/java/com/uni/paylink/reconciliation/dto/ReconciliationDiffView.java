package com.uni.paylink.reconciliation.dto;

import com.uni.paylink.Money;
import java.time.Instant;
import java.util.UUID;

/** One difference for support to review (US-25, HC-07). */
public record ReconciliationDiffView(
        UUID id,
        String type,
        String paymentReference,
        UUID paymentId,
        String paymentStatus,
        Money paymentAmount,
        Money settledAmount,
        String details,
        Instant createdAt) {
}
