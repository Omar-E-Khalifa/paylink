package com.uni.paylink.reconciliation.repository;

import com.uni.paylink.reconciliation.entity.ReconciliationPaymentEvent;
import com.uni.paylink.reconciliation.enums.ReconciliationEventType;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of {@code reconciliation_payment_events}, module-private (ADR-0004). */
public interface ReconciliationPaymentEventRepository
        extends JpaRepository<ReconciliationPaymentEvent, UUID> {

    boolean existsByPaymentIdAndEventType(UUID paymentId, ReconciliationEventType eventType);

    List<ReconciliationPaymentEvent> findAllByOrderByOccurredAtDesc();

    List<ReconciliationPaymentEvent> findByBillerCodeOrderByOccurredAtDesc(String billerCode);
}
