package com.uni.paylink.notification.messaging;

import com.uni.paylink.PaymentEvent;
import com.uni.paylink.notification.service.NotificationService;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Consumes payment events from RabbitMQ and hands them to the idempotent notification service
 * (ADR-0004). Malformed messages are rejected and, because requeue is disabled for this listener,
 * routed to the dead-letter queue instead of looping forever.
 */
@Component
@Profile("rabbit")
public class RabbitPaymentEventListener {

    private static final Logger LOG = LoggerFactory.getLogger(RabbitPaymentEventListener.class);

    private final PaymentEventCodec codec;
    private final NotificationService notifications;

    public RabbitPaymentEventListener(PaymentEventCodec codec, NotificationService notifications) {
        this.codec = Objects.requireNonNull(codec, "codec");
        this.notifications = Objects.requireNonNull(notifications, "notifications");
    }

    @RabbitListener(queues = "${paylink.events.rabbit.queue}")
    public void onPaymentEvent(Message message) {
        PaymentEvent event;
        try {
            event = codec.decode(message.getBody());
        } catch (IllegalArgumentException ex) {
            LOG.error("Rejecting malformed payment event message {}",
                    message.getMessageProperties().getMessageId(), ex);
            throw ex;
        }
        notifications.handlePaymentEvent(event);
    }
}
