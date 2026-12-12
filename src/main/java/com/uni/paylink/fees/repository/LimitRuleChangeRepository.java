package com.uni.paylink.fees.repository;

import com.uni.paylink.fees.entity.LimitRuleChange;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of the limit-change history (module-private, ADR-0001). No update, no delete. */
public interface LimitRuleChangeRepository extends JpaRepository<LimitRuleChange, UUID> {

    List<LimitRuleChange> findByVerificationLevelOrderByChangedAtDesc(String verificationLevel);
}
