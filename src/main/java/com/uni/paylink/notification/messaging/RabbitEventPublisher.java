package com.uni.paylink.notification.messaging;

import com.uni.paylink.EventPublisher;
import com.uni.paylink.PaymentEvent;
import com.uni.paylink.notification.service.NotificationService;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * RabbitMQ-backed {@link EventPublisher} used under the {@code rabbit} profile (ADR-0004).
 *
 * <p>Messages are sent only after the payment transaction commits, so a rolled-back payment never
 * reaches the broker. If the broker is unavailable the event is handed directly to the
 * idempotent notification service, keeping notifications working and keeping the payment
 * response independent of RabbitMQ.
 */
@Component
@Profile("rabbit")
public class RabbitEventPublisher implements EventPublisher {

    private static final Logger LOG = LoggerFactory.getLogger(RabbitEventPublisher.class);

    private final RabbitTemplate rabbit;
    private final PaymentEventCodec codec;
    private final NotificationService notifications;
    private final RabbitEventProperties properties;

    public RabbitEventPublisher(RabbitTemplate rabbit, PaymentEventCodec codec,
            NotificationService notifications, RabbitEventProperties properties) {
        this.rabbit = Objects.requireNonNull(rabbit, "rabbit");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.notifications = Objects.requireNonNull(notifications, "notifications");
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    @Override
    public void publish(PaymentEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatch(event);
                }
            });
        } else {
            dispatch(event);
        }
    }

    private void dispatch(PaymentEvent event) {
        try {
            MessageProperties messageProperties = new MessageProperties();
            messageProperties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
            messageProperties.setContentEncoding(StandardCharsets.UTF_8.name());
            messageProperties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            messageProperties.setMessageId(event.paymentId() + ":" + codec.routingKey(event));
            messageProperties.setTimestamp(Date.from(event.occurredAt()));
            rabbit.send(properties.exchange(), codec.routingKey(event),
                    new Message(codec.encode(event), messageProperties));
        } catch (RuntimeException ex) {
            LOG.warn("RabbitMQ publish of payment {} failed; falling back to in-process delivery",
                    event.paymentId(), ex);
            try {
                notifications.handlePaymentEvent(event);
            } catch (RuntimeException fallbackFailure) {
                LOG.error("In-process notification fallback failed for payment {}",
                        event.paymentId(), fallbackFailure);
            }
        }
    }
}
