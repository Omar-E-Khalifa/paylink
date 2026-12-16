package com.uni.paylink.fees.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/**
 * One row of {@code fee_rule_changes} (V2.5): who changed which fee, when, and the rule before and
 * after as JSON. US-21 requires the change itself to be kept, not only the current value.
 */
@Entity
@Table(name = "fee_rule_changes")
public class FeeRuleChange {

    @Id
    private UUID id;

    @Column(name = "fee_rule_id", nullable = false)
    private UUID feeRuleId;

    @Column(name = "service_code", nullable = false, columnDefinition = "text")
    private String serviceCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, columnDefinition = "text")
    private FeeChangeAction action;

    @Column(name = "old_values", columnDefinition = "text")
    private String oldValues;

    @Column(name = "new_values", nullable = false, columnDefinition = "text")
    private String newValues;

    @Column(name = "changed_by", nullable = false)
    private UUID changedBy;

    @CreationTimestamp
    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    /** JPA only. */
    protected FeeRuleChange() {
    }

    public static FeeRuleChange of(UUID feeRuleId, String serviceCode, FeeChangeAction action,
            String oldValues, String newValues, UUID changedBy) {
        FeeRuleChange change = new FeeRuleChange();
        change.id = UUID.randomUUID();
        change.feeRuleId = feeRuleId;
        change.serviceCode = serviceCode;
        change.action = action;
        change.oldValues = oldValues;
        change.newValues = newValues;
        change.changedBy = changedBy;
        return change;
    }

    public UUID getId() {
        return id;
    }

    public UUID getFeeRuleId() {
        return feeRuleId;
    }

    public String getServiceCode() {
        return serviceCode;
    }

    public FeeChangeAction getAction() {
        return action;
    }

    public String getOldValues() {
        return oldValues;
    }

    public String getNewValues() {
        return newValues;
    }

    public UUID getChangedBy() {
        return changedBy;
    }

    public Instant getChangedAt() {
        return changedAt;
    }
}
