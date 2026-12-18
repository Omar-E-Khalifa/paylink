package com.uni.paylink.reconciliation.messaging;

import com.uni.paylink.PaymentEvent;
import com.uni.paylink.reconciliation.service.ReconciliationEventService;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Consumes payment outcomes from the reconciliation-owned RabbitMQ queue and records them in the
 * idempotent event journal (ADR-0004). Malformed messages throw, so with requeue disabled they
 * are dead-lettered to {@code paylink.reconciliation.payment-events.dlq}.
 */
@Component
@Profile("rabbit")
public class ReconciliationPaymentEventListener {

    private static final Logger LOG =
            LoggerFactory.getLogger(ReconciliationPaymentEventListener.class);

    private final ReconciliationEventCodec codec;
    private final ReconciliationEventService events;

    public ReconciliationPaymentEventListener(ReconciliationEventCodec codec,
            ReconciliationEventService events) {
        this.codec = Objects.requireNonNull(codec, "codec");
        this.events = Objects.requireNonNull(events, "events");
    }

    @RabbitListener(queues = "${paylink.reconciliation.events.queue:"
            + "paylink.reconciliation.payment-events}")
    public void onPaymentEvent(Message message) {
        Objects.requireNonNull(message, "message");
        PaymentEvent event;
        try {
            event = codec.decode(message.getBody());
        } catch (IllegalArgumentException invalid) {
            LOG.error("Rejecting malformed reconciliation payment event message {}",
                    message.getMessageProperties().getMessageId(), invalid);
            throw invalid;
        }
        if (events.record(event)) {
            LOG.debug("Recorded reconciliation event {} for {}",
                    event.getClass().getSimpleName(), event.reference());
        } else {
            LOG.debug("Ignored duplicate reconciliation event for {}", event.reference());
        }
    }
}
