package com.uni.paylink.payment.repository;

import com.uni.paylink.payment.entity.PaymentStatusHistoryJpaEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data access to the append-only {@code payment_status_history}. */
public interface PaymentHistoryRowRepository extends JpaRepository<PaymentStatusHistoryJpaEntity, UUID> {

    List<PaymentStatusHistoryJpaEntity> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);
}
