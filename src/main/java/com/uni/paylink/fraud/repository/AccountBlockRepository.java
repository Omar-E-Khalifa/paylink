package com.uni.paylink.fraud.repository;

import com.uni.paylink.fraud.entity.AccountBlock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port of {@code account_blocks}, module-private (ADR-0001). */
public interface AccountBlockRepository extends JpaRepository<AccountBlock, UUID> {

    /**
     * Blocks that still apply to the customer at {@code at}: not lifted, and either indefinite
     * or with an expiry strictly after {@code at}. Order is newest first.
     */
    @Query("select b from AccountBlock b"
            + " where b.userId = :userId"
            + " and b.liftedAt is null"
            + " and (b.blockedUntil is null or b.blockedUntil > :at)"
            + " order by b.blockedAt desc")
    List<AccountBlock> findActive(@Param("userId") UUID userId, @Param("at") Instant at);
}
