package com.uni.paylink.fees.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * One row of {@code limit_rules}: the daily payment limit of a verification level (US-05).
 *
 * <p>The level is a string, not the accounts enum: accounts keeps {@code VerificationLevel} private
 * and publishes it as a string in {@code UserView}, which is exactly what Payment Processing has
 * when it asks for the limit.
 */
@Entity
@Table(name = "limit_rules")
public class LimitRule {

    @Id
    @Column(name = "verification_level", columnDefinition = "text")
    private String verificationLevel;

    @Column(name = "daily_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal dailyLimit;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "updated_by", nullable = false)
    private UUID updatedBy;

    /** JPA only. */
    protected LimitRule() {
    }

    public void update(BigDecimal dailyLimit, UUID actorId) {
        this.dailyLimit = dailyLimit;
        this.updatedBy = actorId;
    }

    public String getVerificationLevel() {
        return verificationLevel;
    }

    public BigDecimal getDailyLimit() {
        return dailyLimit;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public UUID getUpdatedBy() {
        return updatedBy;
    }
}
