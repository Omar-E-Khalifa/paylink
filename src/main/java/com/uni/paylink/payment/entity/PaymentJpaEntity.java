package com.uni.paylink.payment.entity;

import com.uni.paylink.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Table mapping of {@link Payment} on {@code payments} (V2_7). {@code Payment} stays free of JPA
 * (ADR-0001 naming rule); this class only copies state in and out. Timestamps are cut to
 * microseconds, the precision of {@code timestamptz}, so a payment reads back exactly as written.
 */
@Entity
@Table(name = "payments")
public class PaymentJpaEntity {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private String reference;

    @Column(name = "idempotency_key", nullable = false, updatable = false, columnDefinition = "text")
    private String idempotencyKey;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "wallet_id", nullable = false, updatable = false)
    private UUID walletId;

    @Column(name = "agent_id", updatable = false)
    private UUID agentId;

    @Column(name = "biller_id", nullable = false, updatable = false)
    private UUID billerId;

    @Column(name = "service_id", nullable = false, updatable = false)
    private UUID serviceId;

    @Column(name = "account_identifier", nullable = false, updatable = false, columnDefinition = "text")
    private String accountIdentifier;

    @Column(name = "bill_amount", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal billAmount;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal fee;

    @Column(name = "total_amount", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal totalAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, columnDefinition = "text")
    private PaymentStatus status;

    @Column(name = "biller_reference", columnDefinition = "text")
    private String billerReference;

    @Column(name = "failure_code", columnDefinition = "text")
    private String failureCode;

    @Column(name = "failure_message", columnDefinition = "text")
    private String failureMessage;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private Long version;

    /** JPA only. */
    protected PaymentJpaEntity() {
    }

    /** A row for a payment that was never stored; the version stays null so JPA inserts it. */
    public static PaymentJpaEntity newRow(Payment payment) {
        PaymentJpaEntity row = new PaymentJpaEntity();
        row.id = payment.getId();
        row.reference = payment.getReference();
        row.idempotencyKey = payment.getIdempotencyKey();
        row.customerId = payment.getCustomerId();
        row.walletId = payment.getWalletId();
        row.agentId = payment.getAgentId();
        row.billerId = payment.getBillerId();
        row.serviceId = payment.getServiceId();
        row.accountIdentifier = payment.getAccountIdentifier();
        row.billAmount = payment.getBillAmount().amount();
        row.fee = payment.getFee().amount();
        row.totalAmount = payment.getTotalAmount().amount();
        row.createdAt = micros(payment.getCreatedAt());
        row.copyStateFrom(payment);
        return row;
    }

    /** Copies what can change after creation: status, outcome fields and retry bookkeeping. */
    public void copyStateFrom(Payment payment) {
        this.status = payment.getStatus();
        this.billerReference = payment.getBillerReference();
        this.failureCode = payment.getFailureCode();
        this.failureMessage = payment.getFailureMessage();
        this.sentAt = micros(payment.getSentAt());
        this.completedAt = micros(payment.getCompletedAt());
        this.nextRetryAt = micros(payment.getNextRetryAt());
        this.retryCount = payment.getRetryCount();
        this.updatedAt = micros(payment.getUpdatedAt());
    }

    public Payment toPayment(List<PaymentStatusHistory> history) {
        return Payment.restore(new PaymentSnapshot(id, reference, idempotencyKey, customerId, walletId,
                agentId, billerId, serviceId, accountIdentifier, new Money(billAmount), new Money(fee),
                status, billerReference, failureCode, failureMessage, sentAt, completedAt, nextRetryAt,
                retryCount, createdAt, updatedAt, version == null ? 0L : version), history);
    }

    static Instant micros(Instant instant) {
        return instant == null ? null : instant.truncatedTo(ChronoUnit.MICROS);
    }

    public UUID getId() {
        return id;
    }

    public long getVersion() {
        return version == null ? 0L : version;
    }
}
