package com.uni.paylink.fraud.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One row of {@code account_blocks} (V2_8): either a support block with no expiry or a
 * ten-minute velocity block inserted by the fraud chain (FR-19, US-27).
 *
 * <p>{@code user_type} is omitted on purpose: the database default fixes it to {@code CUSTOMER}
 * and the composite foreign key to {@code users(id, user_type)} rejects any other account type.
 */
@Entity
@Table(name = "account_blocks")
public class AccountBlock {

    public static final String RULE_SUPPORT = "SUPPORT";
    public static final String RULE_VELOCITY = "VELOCITY";

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false, columnDefinition = "text")
    private String rule;

    @Column(nullable = false, columnDefinition = "text")
    private String reason;

    @Column(name = "blocked_at", nullable = false)
    private Instant blockedAt;

    @Column(name = "blocked_until")
    private Instant blockedUntil;

    @Column(name = "blocked_by")
    private UUID blockedBy;

    @Column(name = "lifted_at")
    private Instant liftedAt;

    @Column(name = "lifted_by")
    private UUID liftedBy;

    /** JPA only. */
    protected AccountBlock() {
    }

    private AccountBlock(UUID id, UUID userId, String rule, String reason, Instant blockedAt,
            Instant blockedUntil, UUID blockedBy) {
        this.id = id;
        this.userId = Objects.requireNonNull(userId, "userId");
        this.rule = Objects.requireNonNull(rule, "rule");
        this.reason = Objects.requireNonNull(reason, "reason");
        this.blockedAt = Objects.requireNonNull(blockedAt, "blockedAt");
        this.blockedUntil = blockedUntil;
        this.blockedBy = blockedBy;
    }

    /** US-27: a support/admin block that stays until it is lifted. */
    public static AccountBlock support(UUID userId, String reason, UUID actorId, Instant at) {
        Objects.requireNonNull(actorId, "actorId");
        return new AccountBlock(UUID.randomUUID(), userId, RULE_SUPPORT, reason, at, null,
                actorId);
    }

    /** FR-19: a timed block created by the velocity rule, with no human actor. */
    public static AccountBlock velocity(UUID userId, String reason, Instant at, Instant until) {
        Objects.requireNonNull(until, "until");
        if (!until.isAfter(at)) {
            throw new IllegalArgumentException("A temporary block must end after it starts");
        }
        return new AccountBlock(UUID.randomUUID(), userId, RULE_VELOCITY, reason, at, until,
                null);
    }

    /** Ends an active block; the row is kept as evidence for audit and support. */
    public void lift(UUID actorId, Instant at) {
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(at, "at");
        if (liftedAt != null) {
            throw new IllegalStateException("Account block is already lifted");
        }
        this.liftedAt = at;
        this.liftedBy = actorId;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getRule() {
        return rule;
    }

    public String getReason() {
        return reason;
    }

    public Instant getBlockedAt() {
        return blockedAt;
    }

    public Instant getBlockedUntil() {
        return blockedUntil;
    }

    public UUID getBlockedBy() {
        return blockedBy;
    }

    public Instant getLiftedAt() {
        return liftedAt;
    }

    public UUID getLiftedBy() {
        return liftedBy;
    }
}
