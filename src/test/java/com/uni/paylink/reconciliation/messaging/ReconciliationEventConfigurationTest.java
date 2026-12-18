package com.uni.paylink.reconciliation.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;

/**
 * Reconciliation binds its own durable queue to the shared payment-events exchange and routes
 * rejected messages to its own dead-letter queue (ADR-0004).
 */
class ReconciliationEventConfigurationTest {

    private static final ReconciliationEventProperties PROPERTIES = new ReconciliationEventProperties(
            "paylink.payment.events",
            "payment.completed",
            "payment.failed",
            "paylink.reconciliation.payment-events",
            "paylink.payment.events.dlx",
            "paylink.reconciliation.payment-events.dlq",
            "reconciliation.events.dead");

    @Test
    void declaresDurableQueueBoundToBothPaymentOutcomeKeys() {
        ReconciliationEventConfiguration configuration = new ReconciliationEventConfiguration();

        DirectExchange exchange = configuration.reconciliationPaymentEventsExchange(PROPERTIES);
        Queue queue = configuration.reconciliationPaymentEventsQueue(PROPERTIES);
        Binding completed = configuration.reconciliationCompletedBinding(queue, exchange, PROPERTIES);
        Binding failed = configuration.reconciliationFailedBinding(queue, exchange, PROPERTIES);

        assertEquals("paylink.payment.events", exchange.getName());
        assertTrue(exchange.isDurable());
        assertEquals("paylink.reconciliation.payment-events", queue.getName());
        assertTrue(queue.isDurable());
        assertEquals(PROPERTIES.deadLetterExchange(),
                queue.getArguments().get("x-dead-letter-exchange"));
        assertEquals(PROPERTIES.deadLetterRoutingKey(),
                queue.getArguments().get("x-dead-letter-routing-key"));
        assertEquals("paylink.reconciliation.payment-events", completed.getDestination());
        assertEquals("paylink.payment.events", completed.getExchange());
        assertEquals("payment.completed", completed.getRoutingKey());
        assertEquals("payment.failed", failed.getRoutingKey());
        assertEquals(completed.getDestination(), failed.getDestination());
    }

    @Test
    void declaresDedicatedDeadLetterQueueAndExchange() {
        ReconciliationEventConfiguration configuration = new ReconciliationEventConfiguration();

        DirectExchange deadLetterExchange =
                configuration.reconciliationDeadLetterExchange(PROPERTIES);
        Queue deadLetterQueue = configuration.reconciliationDeadLetterQueue(PROPERTIES);
        Binding deadLetterBinding = configuration.reconciliationDeadLetterBinding(
                deadLetterQueue, deadLetterExchange, PROPERTIES);

        assertEquals("paylink.payment.events.dlx", deadLetterExchange.getName());
        assertTrue(deadLetterExchange.isDurable());
        assertEquals("paylink.reconciliation.payment-events.dlq", deadLetterQueue.getName());
        assertTrue(deadLetterQueue.isDurable());
        assertEquals("reconciliation.events.dead", deadLetterBinding.getRoutingKey());
    }
}
