package com.uni.paylink.reconciliation.repository;

import com.uni.paylink.reconciliation.entity.ReconciliationDiff;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of {@code reconciliation_diffs}, module-private (ADR-0001/0003). */
public interface ReconciliationDiffRepository extends JpaRepository<ReconciliationDiff, UUID> {

    List<ReconciliationDiff> findByRunIdOrderByCreatedAtAscIdAsc(UUID runId);
}
