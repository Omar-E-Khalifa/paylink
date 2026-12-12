package com.uni.paylink.fees.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/** One row of {@code limit_rule_changes}: the before/after of one limit update (US-21). */
@Entity
@Table(name = "limit_rule_changes")
public class LimitRuleChange {

    @Id
    private UUID id;

    @Column(name = "verification_level", nullable = false, columnDefinition = "text")
    private String verificationLevel;

    @Column(name = "old_daily_limit", precision = 19, scale = 2)
    private BigDecimal oldDailyLimit;

    @Column(name = "new_daily_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal newDailyLimit;

    @Column(name = "changed_by", nullable = false)
    private UUID changedBy;

    @CreationTimestamp
    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    /** JPA only. */
    protected LimitRuleChange() {
    }

    public static LimitRuleChange of(String verificationLevel, BigDecimal oldDailyLimit,
            BigDecimal newDailyLimit, UUID changedBy) {
        LimitRuleChange change = new LimitRuleChange();
        change.id = UUID.randomUUID();
        change.verificationLevel = verificationLevel;
        change.oldDailyLimit = oldDailyLimit;
        change.newDailyLimit = newDailyLimit;
        change.changedBy = changedBy;
        return change;
    }

    public UUID getId() {
        return id;
    }

    public String getVerificationLevel() {
        return verificationLevel;
    }

    public BigDecimal getOldDailyLimit() {
        return oldDailyLimit;
    }

    public BigDecimal getNewDailyLimit() {
        return newDailyLimit;
    }

    public UUID getChangedBy() {
        return changedBy;
    }

    public Instant getChangedAt() {
        return changedAt;
    }
}
