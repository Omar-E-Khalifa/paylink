package com.uni.paylink.platform.audit.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/**
 * One row of {@code audit_log} (V2.6). Append-only: the database trigger rejects updates and
 * deletes, so this class has no setters after the factory.
 *
 * <p>{@code details} is a JSON snapshot stored as text, the same convention as
 * {@code fee_rule_changes}: a new audited action must not require a schema change.
 */
@Entity
@Table(name = "audit_log")
public class AuditLogEntry {

    @Id
    private UUID id;

    @Column(name = "actor_id", nullable = false)
    private UUID actorId;

    @Column(nullable = false, columnDefinition = "text")
    private String action;

    @Column(name = "entity_type", nullable = false, columnDefinition = "text")
    private String entityType;

    @Column(name = "entity_id", columnDefinition = "text")
    private String entityId;

    @Column(columnDefinition = "text")
    private String details;

    @Column(nullable = false, columnDefinition = "text")
    private String reason;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** JPA only. */
    protected AuditLogEntry() {
    }

    public static AuditLogEntry record(UUID actorId, String action, String entityType,
            String entityId, String reason, String details) {
        AuditLogEntry entry = new AuditLogEntry();
        entry.id = UUID.randomUUID();
        entry.actorId = Objects.requireNonNull(actorId, "actorId");
        entry.action = requireText(action, "action");
        entry.entityType = requireText(entityType, "entityType");
        entry.entityId = entityId;
        entry.reason = requireText(reason, "reason");
        entry.details = details;
        return entry;
    }

    public UUID getId() {
        return id;
    }

    public UUID getActorId() {
        return actorId;
    }

    public String getAction() {
        return action;
    }

    public String getEntityType() {
        return entityType;
    }

    public String getEntityId() {
        return entityId;
    }

    public String getDetails() {
        return details;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }
}
