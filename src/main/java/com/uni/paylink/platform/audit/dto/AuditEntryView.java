package com.uni.paylink.platform.audit.dto;

import com.uni.paylink.platform.audit.entity.AuditLogEntry;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Published view of one audit record (US-26). {@code details} is the parsed JSON snapshot; it is
 * empty when the action had no extra data.
 */
public record AuditEntryView(
        UUID id,
        UUID actorId,
        String action,
        String entityType,
        String entityId,
        Map<String, Object> details,
        String reason,
        Instant createdAt) {

    public static AuditEntryView of(AuditLogEntry entry, Map<String, Object> details) {
        return new AuditEntryView(
                entry.getId(),
                entry.getActorId(),
                entry.getAction(),
                entry.getEntityType(),
                entry.getEntityId(),
                details,
                entry.getReason(),
                entry.getCreatedAt());
    }
}
