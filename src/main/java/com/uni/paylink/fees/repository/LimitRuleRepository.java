package com.uni.paylink.fees.repository;

import com.uni.paylink.fees.entity.LimitRule;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of the daily limits (module-private, ADR-0001). */
public interface LimitRuleRepository extends JpaRepository<LimitRule, String> {
}
