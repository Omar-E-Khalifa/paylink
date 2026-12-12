package com.uni.paylink.fees.repository;

import com.uni.paylink.fees.entity.FeeRule;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of the fee rules (module-private, ADR-0001). */
public interface FeeRuleRepository extends JpaRepository<FeeRule, UUID> {

    Optional<FeeRule> findByServiceCode(String serviceCode);
}
