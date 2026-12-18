package com.uni.paylink.notification.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * RabbitMQ names for the payment-event exchange, queue, routing keys and dead-letter route
 * (ADR-0004). Bound from {@code paylink.events.rabbit.*} under the {@code rabbit} profile.
 */
@ConfigurationProperties(prefix = "paylink.events.rabbit")
public record RabbitEventProperties(
        String exchange,
        String completedKey,
        String failedKey,
        String queue,
        String deadLetterExchange,
        String deadLetterQueue,
        String deadLetterRoutingKey) {
}
