package com.uni.paylink.reconciliation.entity;

import com.uni.paylink.Money;
import com.uni.paylink.reconciliation.enums.DiffType;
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

/** One difference or failed step recorded by a reconciliation run (US-25, HC-07). */
@Entity
@Table(name = "reconciliation_diffs")
public class ReconciliationDiff {

    @Id
    private UUID id;

    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "settlement_record_id")
    private UUID settlementRecordId;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "payment_reference")
    private String paymentReference;

    @Column(name = "payment_status")
    private String paymentStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "diff_type", nullable = false, length = 32)
    private DiffType diffType;

    @Column(name = "payment_amount", precision = 19, scale = 2)
    private BigDecimal paymentAmount;

    @Column(name = "settled_amount", precision = 19, scale = 2)
    private BigDecimal settledAmount;

    @Column(nullable = false, columnDefinition = "text")
    private String details;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ReconciliationDiff() {
        // JPA
    }

    private ReconciliationDiff(UUID id, UUID runId, UUID settlementRecordId, UUID paymentId,
            String paymentReference, String paymentStatus, DiffType diffType, BigDecimal paymentAmount,
            BigDecimal settledAmount, String details, Instant createdAt) {
        this.id = id;
        this.runId = runId;
        this.settlementRecordId = settlementRecordId;
        this.paymentId = paymentId;
        this.paymentReference = paymentReference;
        this.paymentStatus = paymentStatus;
        this.diffType = diffType;
        this.paymentAmount = paymentAmount;
        this.settledAmount = settledAmount;
        this.details = details;
        this.createdAt = createdAt;
    }

    public static ReconciliationDiff of(UUID runId, UUID settlementRecordId, UUID paymentId,
            String paymentReference, String paymentStatus, DiffType diffType, Money paymentAmount,
            Money settledAmount, String details, Instant createdAt) {
        return new ReconciliationDiff(UUID.randomUUID(), Objects.requireNonNull(runId, "runId"),
                settlementRecordId, paymentId, paymentReference, paymentStatus,
                Objects.requireNonNull(diffType, "diffType"),
                paymentAmount == null ? null : paymentAmount.amount(),
                settledAmount == null ? null : settledAmount.amount(),
                Objects.requireNonNull(details, "details"),
                Objects.requireNonNull(createdAt, "createdAt"));
    }

    public UUID getId() {
        return id;
    }

    public UUID getRunId() {
        return runId;
    }

    public UUID getSettlementRecordId() {
        return settlementRecordId;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public String getPaymentReference() {
        return paymentReference;
    }

    public String getPaymentStatus() {
        return paymentStatus;
    }

    public DiffType getDiffType() {
        return diffType;
    }

    public BigDecimal getPaymentAmount() {
        return paymentAmount;
    }

    public BigDecimal getSettledAmount() {
        return settledAmount;
    }

    public String getDetails() {
        return details;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
