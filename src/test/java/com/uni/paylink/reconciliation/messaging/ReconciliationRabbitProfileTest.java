package com.uni.paylink.reconciliation.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.uni.paylink.support.DatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

/**
 * The {@code rabbit} profile activates the reconciliation topology and listener with the
 * default exchange/queue names, without starting a broker connection in tests.
 */
@ActiveProfiles("rabbit")
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "management.health.rabbit.enabled=false"
})
class ReconciliationRabbitProfileTest extends DatabaseTest {

    @Autowired
    private ReconciliationEventProperties properties;

    @Autowired
    private ReconciliationPaymentEventListener listener;

    @Autowired
    private ApplicationContext context;

    @Test
    void rabbitProfileWiresDedicatedReconciliationQueueAndConsumer() {
        assertEquals("paylink.payment.events", properties.exchange());
        assertEquals("payment.completed", properties.completedKey());
        assertEquals("payment.failed", properties.failedKey());
        assertEquals("paylink.reconciliation.payment-events", properties.queue());
        assertEquals("paylink.payment.events.dlx", properties.deadLetterExchange());
        assertEquals("paylink.reconciliation.payment-events.dlq", properties.deadLetterQueue());
        Queue queue = context.getBean("reconciliationPaymentEventsQueue", Queue.class);
        assertEquals("paylink.reconciliation.payment-events", queue.getName());
        assertEquals("paylink.payment.events.dlx",
                queue.getArguments().get("x-dead-letter-exchange"));
        assertNotNull(listener);
    }
}
