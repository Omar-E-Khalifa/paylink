package com.uni.paylink.platform.audit.controller;

import com.uni.paylink.platform.audit.dto.AuditEntryView;
import com.uni.paylink.platform.audit.service.AuditService;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read side of the audit log (US-26): an administrator or auditor reviews who did what and why.
 *
 * <p>There is no write endpoint. Rows are appended by the service that performs the action, inside
 * that action's transaction, and the database trigger rejects every update and delete.
 */
@RestController
@RequestMapping("/admin/audit")
@PreAuthorize("hasAnyRole('ADMIN','AUDITOR')")
public class AuditController {

    private final AuditService audit;

    public AuditController(AuditService audit) {
        this.audit = audit;
    }

    /** The newest audited actions across all entities. */
    @GetMapping
    public List<AuditEntryView> recent() {
        return audit.recent();
    }

    /** The trail of one entity, newest first. */
    @GetMapping("/{entityType}/{entityId}")
    public List<AuditEntryView> history(@PathVariable String entityType,
            @PathVariable String entityId) {
        return audit.history(entityType, entityId);
    }
}
