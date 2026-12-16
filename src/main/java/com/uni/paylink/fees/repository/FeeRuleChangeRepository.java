package com.uni.paylink.fees.repository;

import com.uni.paylink.fees.entity.FeeRuleChange;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of the fee-change history (module-private, ADR-0001). No update, no delete. */
public interface FeeRuleChangeRepository extends JpaRepository<FeeRuleChange, UUID> {

    List<FeeRuleChange> findByServiceCodeOrderByChangedAtDesc(String serviceCode);
}
