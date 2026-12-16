package com.uni.paylink.wallet.entity;

import com.uni.paylink.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/**
 * One append-only row of {@code ledger_entries} (V1). {@code availableAfter} and {@code heldAfter}
 * are the wallet balances immediately after this entry, so the current balance is the newest row
 * and the row itself proves the balance never went negative.
 */
@Entity
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "wallet_id", nullable = false)
    private UUID walletId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, columnDefinition = "text")
    private LedgerEntryType entryType;

    @Convert(converter = MoneyConverter.class)
    @Column(nullable = false, precision = 19, scale = 2)
    private Money amount;

    @Convert(converter = MoneyConverter.class)
    @Column(name = "available_after", nullable = false, precision = 19, scale = 2)
    private Money availableAfter;

    @Convert(converter = MoneyConverter.class)
    @Column(name = "held_after", nullable = false, precision = 19, scale = 2)
    private Money heldAfter;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "refund_id")
    private UUID refundId;

    @Column(columnDefinition = "text")
    private String reference;

    @Column(nullable = false, columnDefinition = "text")
    private String reason;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** JPA only. */
    protected LedgerEntry() {
    }

    public static LedgerEntry of(UUID walletId, LedgerEntryType type, Money amount,
            Money availableAfter, Money heldAfter, UUID paymentId, UUID refundId,
            String reference, String reason, UUID actorId) {
        LedgerEntry entry = new LedgerEntry();
        entry.walletId = walletId;
        entry.entryType = type;
        entry.amount = amount;
        entry.availableAfter = availableAfter;
        entry.heldAfter = heldAfter;
        entry.paymentId = paymentId;
        entry.refundId = refundId;
        entry.reference = reference;
        entry.reason = reason;
        entry.createdBy = actorId;
        return entry;
    }

    public Long getId() {
        return id;
    }

    public UUID getWalletId() {
        return walletId;
    }

    public LedgerEntryType getEntryType() {
        return entryType;
    }

    public Money getAmount() {
        return amount;
    }

    public Money getAvailableAfter() {
        return availableAfter;
    }

    public Money getHeldAfter() {
        return heldAfter;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public UUID getRefundId() {
        return refundId;
    }

    public String getReference() {
        return reference;
    }

    public String getReason() {
        return reason;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
