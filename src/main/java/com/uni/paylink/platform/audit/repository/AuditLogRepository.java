package com.uni.paylink.platform.audit.repository;

import com.uni.paylink.platform.audit.entity.AuditLogEntry;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persistence port of the audit log (module-private, ADR-0001). The table is append-only; there is
 * deliberately no update or delete method.
 */
public interface AuditLogRepository extends JpaRepository<AuditLogEntry, UUID> {

    List<AuditLogEntry> findByEntityTypeAndEntityIdOrderByCreatedAtDesc(String entityType,
            String entityId);

    List<AuditLogEntry> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
