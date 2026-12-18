package com.uni.paylink.reconciliation.dto;

import com.uni.paylink.Money;
import com.uni.paylink.reconciliation.entity.ReconciliationPaymentEvent;
import java.time.Instant;
import java.util.UUID;

/** One payment outcome recorded in the reconciliation event journal (ADR-0004). */
public record ReconciliationPaymentEventView(
        UUID id,
        UUID paymentId,
        String paymentReference,
        String eventType,
        String billerCode,
        Money billAmount,
        String failureCode,
        Instant occurredAt,
        Instant receivedAt) {

    public static ReconciliationPaymentEventView of(ReconciliationPaymentEvent event) {
        return new ReconciliationPaymentEventView(
                event.getId(),
                event.getPaymentId(),
                event.getPaymentReference(),
                event.getEventType().name(),
                event.getBillerCode(),
                new Money(event.getBillAmount()),
                event.getFailureCode(),
                event.getOccurredAt(),
                event.getReceivedAt());
    }
}
