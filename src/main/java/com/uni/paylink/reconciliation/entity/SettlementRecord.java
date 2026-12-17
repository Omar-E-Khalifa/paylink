package com.uni.paylink.reconciliation.entity;

import com.uni.paylink.reconciliation.dto.SettlementLine;
import com.uni.paylink.reconciliation.enums.MatchResult;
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

/** One line of a settlement file as parsed and matched by a reconciliation run (V2_10). */
@Entity
@Table(name = "settlement_records")
public class SettlementRecord {

    @Id
    private UUID id;

    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "biller_code", nullable = false, length = 30)
    private String billerCode;

    @Column(name = "payment_reference", nullable = false)
    private String paymentReference;

    @Column(name = "biller_reference")
    private String billerReference;

    @Column(name = "account_identifier", nullable = false)
    private String accountIdentifier;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "paid_at", nullable = false)
    private Instant paidAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_result", nullable = false, length = 24)
    private MatchResult matchResult;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected SettlementRecord() {
        // JPA
    }

    private SettlementRecord(UUID id, UUID runId, String billerCode, SettlementLine line,
            MatchResult matchResult, Instant createdAt) {
        this.id = id;
        this.runId = runId;
        this.billerCode = billerCode;
        this.paymentReference = line.reference();
        this.billerReference = line.billerReference();
        this.accountIdentifier = line.accountIdentifier();
        this.amount = line.amount();
        this.paidAt = line.paidAt();
        this.matchResult = matchResult;
        this.createdAt = createdAt;
    }

    public static SettlementRecord of(UUID runId, String billerCode, SettlementLine line,
            MatchResult matchResult, Instant createdAt) {
        return new SettlementRecord(UUID.randomUUID(), Objects.requireNonNull(runId, "runId"),
                Objects.requireNonNull(billerCode, "billerCode"), Objects.requireNonNull(line, "line"),
                Objects.requireNonNull(matchResult, "matchResult"), Objects.requireNonNull(createdAt, "createdAt"));
    }

    public UUID getId() {
        return id;
    }

    public UUID getRunId() {
        return runId;
    }

    public String getBillerCode() {
        return billerCode;
    }

    public String getPaymentReference() {
        return paymentReference;
    }

    public String getBillerReference() {
        return billerReference;
    }

    public String getAccountIdentifier() {
        return accountIdentifier;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    public MatchResult getMatchResult() {
        return matchResult;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
