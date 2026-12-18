package com.uni.paylink.reconciliation.entity;

import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.PaymentEvent;
import com.uni.paylink.PaymentFailedEvent;
import com.uni.paylink.reconciliation.enums.ReconciliationEventType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Idempotent reconciliation projection of one payment outcome received from RabbitMQ (V2_11).
 * The unique pair (payment_id, event_type) absorbs at-least-once redelivery (ADR-0004).
 */
@Entity
@Table(name = "reconciliation_payment_events")
public class ReconciliationPaymentEvent {

    @Id
    private UUID id;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, length = 24)
    private ReconciliationEventType eventType;

    @Column(name = "payment_reference", nullable = false, updatable = false)
    private String paymentReference;

    @Column(name = "biller_code", nullable = false, updatable = false, length = 30)
    private String billerCode;

    @Column(name = "bill_amount", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal billAmount;

    @Column(name = "failure_code", length = 255, updatable = false)
    private String failureCode;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    protected ReconciliationPaymentEvent() {
        // JPA
    }

    private ReconciliationPaymentEvent(UUID id, UUID paymentId, ReconciliationEventType eventType,
            String paymentReference, String billerCode, BigDecimal billAmount, String failureCode,
            Instant occurredAt, Instant receivedAt) {
        this.id = id;
        this.paymentId = paymentId;
        this.eventType = eventType;
        this.paymentReference = paymentReference;
        this.billerCode = billerCode;
        this.billAmount = billAmount;
        this.failureCode = failureCode;
        this.occurredAt = occurredAt;
        this.receivedAt = receivedAt;
    }

    public static ReconciliationEventType typeOf(PaymentEvent event) {
        Objects.requireNonNull(event, "event");
        if (event instanceof PaymentCompletedEvent) {
            return ReconciliationEventType.PAYMENT_COMPLETED;
        }
        if (event instanceof PaymentFailedEvent) {
            return ReconciliationEventType.PAYMENT_FAILED;
        }
        throw new IllegalArgumentException(
                "Unsupported payment event: " + event.getClass().getName());
    }

    public static ReconciliationPaymentEvent of(PaymentEvent event, Instant receivedAt) {
        Objects.requireNonNull(receivedAt, "receivedAt");
        ReconciliationEventType type = typeOf(event);
        String billerCode;
        BigDecimal billAmount;
        String failureCode = null;
        if (event instanceof PaymentCompletedEvent completed) {
            billerCode = completed.billerCode();
            billAmount = completed.billAmount().amount();
        } else if (event instanceof PaymentFailedEvent failed) {
            billerCode = failed.billerCode();
            billAmount = failed.billAmount().amount();
            failureCode = failed.failureCode();
        } else {
            throw new IllegalArgumentException(
                    "Unsupported payment event: " + event.getClass().getName());
        }
        return new ReconciliationPaymentEvent(UUID.randomUUID(), event.paymentId(), type,
                event.reference(), billerCode, billAmount, failureCode, event.occurredAt(),
                receivedAt);
    }

    public UUID getId() {
        return id;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public ReconciliationEventType getEventType() {
        return eventType;
    }

    public String getPaymentReference() {
        return paymentReference;
    }

    public String getBillerCode() {
        return billerCode;
    }

    public BigDecimal getBillAmount() {
        return billAmount;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }
}
