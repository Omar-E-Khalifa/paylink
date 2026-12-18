package com.uni.paylink.notification.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;

class RabbitEventConfigurationTest {

    private static final RabbitEventProperties PROPERTIES = new RabbitEventProperties(
            "paylink.payment.events",
            "payment.completed",
            "payment.failed",
            "paylink.notifications.payment-events",
            "paylink.payment.events.dlx",
            "paylink.notifications.payment-events.dlq",
            "payment-events.dead");

    @Test
    void declaresDurableQueueWithDeadLetterRouteForBothOutcomes() {
        Declarables declarables =
                new RabbitEventConfiguration().paymentEventTopology(PROPERTIES);

        List<DirectExchange> exchanges = declarables.getDeclarablesByType(DirectExchange.class);
        assertEquals(2, exchanges.size());
        assertTrue(exchanges.stream().allMatch(DirectExchange::isDurable));

        Queue main = declarables.getDeclarablesByType(Queue.class).stream()
                .filter(queue -> PROPERTIES.queue().equals(queue.getName()))
                .findFirst()
                .orElseThrow();
        assertTrue(main.isDurable());
        assertEquals(PROPERTIES.deadLetterExchange(),
                main.getArguments().get("x-dead-letter-exchange"));
        assertEquals(PROPERTIES.deadLetterRoutingKey(),
                main.getArguments().get("x-dead-letter-routing-key"));

        List<String> keys = declarables.getDeclarablesByType(Binding.class).stream()
                .map(Binding::getRoutingKey)
                .toList();
        assertTrue(keys.contains(PROPERTIES.completedKey()));
        assertTrue(keys.contains(PROPERTIES.failedKey()));
        assertTrue(keys.contains(PROPERTIES.deadLetterRoutingKey()));
    }
}
