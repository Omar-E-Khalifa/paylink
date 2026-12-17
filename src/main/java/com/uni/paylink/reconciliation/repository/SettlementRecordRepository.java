package com.uni.paylink.reconciliation.repository;

import com.uni.paylink.reconciliation.entity.SettlementRecord;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of {@code settlement_records}, module-private (ADR-0001/0003). */
public interface SettlementRecordRepository extends JpaRepository<SettlementRecord, UUID> {
}
