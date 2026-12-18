package com.uni.paylink.notification.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.uni.paylink.EventPublisher;
import com.uni.paylink.notification.service.SpringEventPublisher;
import com.uni.paylink.support.DatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Declarables;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Verifies that the {@code rabbit} profile swaps the publisher, binds the broker names from
 * {@code application-rabbit.properties}, and declares the queue topology in the real context.
 */
@ActiveProfiles("rabbit")
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "management.health.rabbit.enabled=false"
})
class RabbitProfileWiringTest extends DatabaseTest {

    @Autowired
    private EventPublisher publisher;

    @Autowired
    private RabbitEventProperties properties;

    @Autowired
    private Declarables declarables;

    @Autowired
    private ListableBeanFactory beans;

    @Test
    void rabbitProfileReplacesInProcessPublisherAndBindsTopology() {
        assertInstanceOf(RabbitEventPublisher.class, publisher);
        assertFalse(beans.getBeanNamesForType(SpringEventPublisher.class).length > 0);
        assertEquals("paylink.payment.events", properties.exchange());
        assertEquals("paylink.notifications.payment-events", properties.queue());
        assertNotNull(declarables);
    }
}
