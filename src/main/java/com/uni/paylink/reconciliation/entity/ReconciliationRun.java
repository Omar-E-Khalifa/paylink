package com.uni.paylink.reconciliation.entity;

import com.uni.paylink.reconciliation.enums.RunStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One reconciliation run over a biller settlement file (US-25, V2_10). */
@Entity
@Table(name = "reconciliation_runs")
public class ReconciliationRun {

    @Id
    private UUID id;

    @Column(name = "biller_code", nullable = false, length = 30)
    private String billerCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private RunStatus status;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "settlement_records", nullable = false)
    private int settlementRecords;

    @Column(nullable = false)
    private int matched;

    @Column(nullable = false)
    private int discrepancies;

    @Column(name = "captured_unknown", nullable = false)
    private int capturedUnknown;

    @Column(name = "refunded_unknown", nullable = false)
    private int refundedUnknown;

    @Column(columnDefinition = "text")
    private String error;

    protected ReconciliationRun() {
        // JPA
    }

    private ReconciliationRun(UUID id, String billerCode, Instant startedAt) {
        this.id = id;
        this.billerCode = billerCode;
        this.status = RunStatus.RUNNING;
        this.startedAt = startedAt;
    }

    public static ReconciliationRun start(String billerCode, Instant startedAt) {
        return new ReconciliationRun(UUID.randomUUID(), Objects.requireNonNull(billerCode, "billerCode"),
                Objects.requireNonNull(startedAt, "startedAt"));
    }

    public void complete(int settlementRecords, int matched, int discrepancies, int capturedUnknown,
            int refundedUnknown, Instant finishedAt) {
        this.settlementRecords = settlementRecords;
        this.matched = matched;
        this.discrepancies = discrepancies;
        this.capturedUnknown = capturedUnknown;
        this.refundedUnknown = refundedUnknown;
        this.status = RunStatus.COMPLETED;
        this.finishedAt = Objects.requireNonNull(finishedAt, "finishedAt");
    }

    public void fail(String error, Instant finishedAt) {
        this.status = RunStatus.FAILED;
        this.error = error;
        this.finishedAt = Objects.requireNonNull(finishedAt, "finishedAt");
    }

    public UUID getId() {
        return id;
    }

    public String getBillerCode() {
        return billerCode;
    }

    public RunStatus getStatus() {
        return status;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public int getSettlementRecords() {
        return settlementRecords;
    }

    public int getMatched() {
        return matched;
    }

    public int getDiscrepancies() {
        return discrepancies;
    }

    public int getCapturedUnknown() {
        return capturedUnknown;
    }

    public int getRefundedUnknown() {
        return refundedUnknown;
    }

    public String getError() {
        return error;
    }
}
