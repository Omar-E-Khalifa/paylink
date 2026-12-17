package com.uni.paylink.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/**
 * Table mapping of one {@link PaymentStatusHistory} entry. The table is append-only (a trigger
 * rejects UPDATE and DELETE), so a row is only ever inserted: {@link #isNew()} is always true and
 * every column is read-only after the insert.
 */
@Entity
@Table(name = "payment_status_history")
public class PaymentStatusHistoryJpaEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, columnDefinition = "text")
    private PaymentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false, columnDefinition = "text")
    private PaymentStatus toStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private TransitionSource source;

    @Column(updatable = false, columnDefinition = "text")
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Transient
    private boolean stored;

    /** JPA only. */
    protected PaymentStatusHistoryJpaEntity() {
        this.stored = true;
    }

    public static PaymentStatusHistoryJpaEntity of(PaymentStatusHistory entry) {
        PaymentStatusHistoryJpaEntity row = new PaymentStatusHistoryJpaEntity();
        row.stored = false;
        row.id = entry.id();
        row.paymentId = entry.paymentId();
        row.fromStatus = entry.fromStatus();
        row.toStatus = entry.toStatus();
        row.source = entry.source();
        row.reason = entry.reason();
        row.createdAt = PaymentJpaEntity.micros(entry.createdAt());
        return row;
    }

    public PaymentStatusHistory toEntry() {
        return new PaymentStatusHistory(id, paymentId, fromStatus, toStatus, source, reason, createdAt);
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return !stored;
    }
}
