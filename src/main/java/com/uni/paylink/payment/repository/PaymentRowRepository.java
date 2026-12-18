package com.uni.paylink.payment.repository;

import com.uni.paylink.payment.entity.PaymentJpaEntity;
import com.uni.paylink.payment.entity.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data access to {@code payments}; wrapped by {@link JpaPaymentRepository}. */
public interface PaymentRowRepository extends JpaRepository<PaymentJpaEntity, UUID> {

    Optional<PaymentJpaEntity> findByReference(String reference);

    Optional<PaymentJpaEntity> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    List<PaymentJpaEntity> findByStatusAndNextRetryAtBefore(PaymentStatus status, Instant now);

    List<PaymentJpaEntity> findByStatus(PaymentStatus status);

    List<PaymentJpaEntity> findByStatusAndSentAtBefore(PaymentStatus status, Instant before);

    @Query("select sum(p.totalAmount) from PaymentJpaEntity p"
            + " where p.customerId = :customerId and p.createdAt >= :since and p.status in :statuses")
    BigDecimal sumTotalsSince(@Param("customerId") UUID customerId, @Param("since") Instant since,
            @Param("statuses") Collection<PaymentStatus> statuses);

    long countByCustomerIdAndCreatedAtGreaterThanEqual(UUID customerId, Instant since);
}
