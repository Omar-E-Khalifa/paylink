package com.uni.paylink;

/**
 * Shared-kernel port for publishing domain events without coupling the producer to its
 * consumers.
 *
 * <p>The current implementation is in-process and publishes after commit; ADR-0004 replaces
 * that single implementation with a RabbitMQ-backed one without changing call sites or event
 * types (ADR-0002).
 */
public interface EventPublisher {

    /**
     * Publishes one payment event to all subscribed handlers.
     *
     * @param event the event to publish; never {@code null}
     */
    void publish(PaymentEvent event);
}
