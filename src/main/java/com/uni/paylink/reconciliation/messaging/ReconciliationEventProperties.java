package com.uni.paylink.reconciliation.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * RabbitMQ names for the reconciliation-owned queue bound to the shared payment-event exchange
 * (ADR-0004). Defaults match the notification topology so the two consumers bind to the same
 * {@code paylink.payment.events} exchange without sharing module classes.
 */
@ConfigurationProperties(prefix = "paylink.reconciliation.events")
public record ReconciliationEventProperties(
        @DefaultValue("paylink.payment.events") String exchange,
        @DefaultValue("payment.completed") String completedKey,
        @DefaultValue("payment.failed") String failedKey,
        @DefaultValue("paylink.reconciliation.payment-events") String queue,
        @DefaultValue("paylink.payment.events.dlx") String deadLetterExchange,
        @DefaultValue("paylink.reconciliation.payment-events.dlq") String deadLetterQueue,
        @DefaultValue("reconciliation.events.dead") String deadLetterRoutingKey) {
}
