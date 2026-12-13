package com.uni.paylink.platform.audit.service;

import com.uni.paylink.platform.audit.dto.AuditEntryView;
import com.uni.paylink.platform.audit.entity.AuditLogEntry;
import com.uni.paylink.platform.audit.repository.AuditLogRepository;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Platform audit service (FR-25, US-26). Feature modules call {@link #record} for an admin action
 * that does not already have a dedicated history table; money movements keep their audit trail in
 * {@code ledger_entries}, and fee/limit changes keep theirs in {@code fee_rule_changes} and
 * {@code limit_rule_changes}.
 *
 * <p>The write joins the caller's transaction: an action and its audit row are committed together,
 * so there is no audited action without a record and no record without the action.
 */
@Service
public class AuditService {

    private static final ObjectMapper JSON = JsonMapper.builder().build();
    private static final int HISTORY_LIMIT = 200;

    private final AuditLogRepository entries;

    public AuditService(AuditLogRepository entries) {
        this.entries = entries;
    }

    /**
     * Appends one audit row and returns its id.
     *
     * @param actorId the administrator or system identity that performed the action
     * @param action a stable name such as {@code BILLER_CREATED}
     * @param entityType the affected entity, for example {@code BILLER} or {@code USER}
     * @param entityId the affected id or business key; may be null for a bulk action
     * @param reason why the action was performed, shown to the auditor
     * @param details optional JSON snapshot of the before/after state
     */
    @Transactional
    public UUID record(UUID actorId, String action, String entityType, String entityId,
            String reason, Map<String, Object> details) {
        Objects.requireNonNull(actorId, "actorId");
        AuditLogEntry entry = AuditLogEntry.record(actorId, action, entityType, entityId, reason,
                json(details));
        entries.save(entry);
        return entry.getId();
    }

    /** Audit rows for one entity, newest first (US-26 support investigation). */
    @Transactional(readOnly = true)
    public List<AuditEntryView> history(String entityType, String entityId) {
        return entries.findByEntityTypeAndEntityIdOrderByCreatedAtDesc(entityType, entityId)
                .stream()
                .map(this::view)
                .toList();
    }

    /** The newest audit rows across all entities, for the auditor screen. */
    @Transactional(readOnly = true)
    public List<AuditEntryView> recent() {
        return entries.findAllByOrderByCreatedAtDesc(PageRequest.of(0, HISTORY_LIMIT))
                .stream()
                .map(this::view)
                .toList();
    }

    private AuditEntryView view(AuditLogEntry entry) {
        return AuditEntryView.of(entry, parse(entry.getDetails()));
    }

    private static String json(Map<String, Object> details) {
        if (details == null || details.isEmpty()) {
            return null;
        }
        try {
            return JSON.writeValueAsString(details);
        } catch (JacksonException impossible) {
            throw new IllegalStateException("Cannot serialize audit details", impossible);
        }
    }

    private static Map<String, Object> parse(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return JSON.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (JacksonException impossible) {
            throw new IllegalStateException("Stored audit details are not valid JSON", impossible);
        }
    }
}
