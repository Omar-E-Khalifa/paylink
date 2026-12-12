package com.uni.paylink.fees.repository;

import com.uni.paylink.fees.entity.FeePromotion;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port of the promotion windows (module-private, ADR-0001). */
public interface FeePromotionRepository extends JpaRepository<FeePromotion, UUID> {

    @Query("select p from FeePromotion p where p.serviceCode = :serviceCode"
            + " and p.startsAt <= :at and p.endsAt > :at")
    List<FeePromotion> findActive(@Param("serviceCode") String serviceCode, @Param("at") Instant at);
}
