package com.uni.paylink.reconciliation.repository;

import com.uni.paylink.reconciliation.entity.ReconciliationRun;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of {@code reconciliation_runs}, module-private (ADR-0001/0003). */
public interface ReconciliationRunRepository extends JpaRepository<ReconciliationRun, UUID> {
}
