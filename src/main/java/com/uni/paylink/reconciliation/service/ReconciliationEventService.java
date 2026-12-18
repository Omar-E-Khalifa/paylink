package com.uni.paylink.reconciliation.service;

import com.uni.paylink.PaymentEvent;
import com.uni.paylink.reconciliation.dto.ReconciliationPaymentEventView;
import com.uni.paylink.reconciliation.entity.ReconciliationPaymentEvent;
import com.uni.paylink.reconciliation.enums.ReconciliationEventType;
import com.uni.paylink.reconciliation.repository.ReconciliationPaymentEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records payment outcomes consumed from RabbitMQ into the reconciliation-owned journal and
 * serves them to admins. Duplicate deliveries are ignored through the unique
 * (payment_id, event_type) rule (ADR-0004).
 */
@Service
public class ReconciliationEventService {

    private final ReconciliationPaymentEventRepository events;
    private final Clock clock;

    public ReconciliationEventService(ReconciliationPaymentEventRepository events, Clock clock) {
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Returns {@code true} when a new row was stored, {@code false} for a duplicate. */
    public boolean record(PaymentEvent event) {
        Objects.requireNonNull(event, "event");
        ReconciliationEventType type = ReconciliationPaymentEvent.typeOf(event);
        if (events.existsByPaymentIdAndEventType(event.paymentId(), type)) {
            return false;
        }
        try {
            events.save(ReconciliationPaymentEvent.of(event, Instant.now(clock)));
            return true;
        } catch (DataIntegrityViolationException duplicate) {
            return false;
        }
    }

    @Transactional(readOnly = true)
    public List<ReconciliationPaymentEventView> list(String billerCode) {
        List<ReconciliationPaymentEvent> rows = (billerCode == null || billerCode.isBlank())
                ? events.findAllByOrderByOccurredAtDesc()
                : events.findByBillerCodeOrderByOccurredAtDesc(
                        billerCode.trim().toUpperCase(Locale.ROOT));
        return rows.stream().map(ReconciliationPaymentEventView::of).toList();
    }
}
