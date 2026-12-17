package com.uni.paylink.notification.service;

import com.uni.paylink.EventPublisher;
import com.uni.paylink.PaymentEvent;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * In-process {@link EventPublisher} backed by Spring's {@link ApplicationEventPublisher}
 * (ADR-0002). Replaced by a RabbitMQ-backed implementation in ADR-0004 without changing callers.
 */
@Component
public class SpringEventPublisher implements EventPublisher {

    private final ApplicationEventPublisher delegate;

    public SpringEventPublisher(ApplicationEventPublisher delegate) {
        this.delegate = delegate;
    }

    @Override
    public void publish(PaymentEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        delegate.publishEvent(event);
    }
}
