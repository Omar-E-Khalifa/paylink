package com.uni.paylink.reconciliation.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Declares the reconciliation-owned durable queue, its binding to the shared payment-event
 * exchange and its own dead-letter route (ADR-0004). Active only under the {@code rabbit}
 * profile; the default profile keeps the in-process event flow.
 */
@Configuration
@Profile("rabbit")
@EnableConfigurationProperties(ReconciliationEventProperties.class)
public class ReconciliationEventConfiguration {

    @Bean
    public DirectExchange reconciliationPaymentEventsExchange(
            ReconciliationEventProperties properties) {
        return new DirectExchange(properties.exchange(), true, false);
    }

    @Bean
    public DirectExchange reconciliationDeadLetterExchange(
            ReconciliationEventProperties properties) {
        return new DirectExchange(properties.deadLetterExchange(), true, false);
    }

    @Bean
    public Queue reconciliationPaymentEventsQueue(ReconciliationEventProperties properties) {
        return QueueBuilder.durable(properties.queue())
                .deadLetterExchange(properties.deadLetterExchange())
                .deadLetterRoutingKey(properties.deadLetterRoutingKey())
                .build();
    }

    @Bean
    public Queue reconciliationDeadLetterQueue(ReconciliationEventProperties properties) {
        return QueueBuilder.durable(properties.deadLetterQueue()).build();
    }

    @Bean
    public Binding reconciliationCompletedBinding(
            @Qualifier("reconciliationPaymentEventsQueue") Queue queue,
            @Qualifier("reconciliationPaymentEventsExchange") DirectExchange exchange,
            ReconciliationEventProperties properties) {
        return BindingBuilder.bind(queue).to(exchange).with(properties.completedKey());
    }

    @Bean
    public Binding reconciliationFailedBinding(
            @Qualifier("reconciliationPaymentEventsQueue") Queue queue,
            @Qualifier("reconciliationPaymentEventsExchange") DirectExchange exchange,
            ReconciliationEventProperties properties) {
        return BindingBuilder.bind(queue).to(exchange).with(properties.failedKey());
    }

    @Bean
    public Binding reconciliationDeadLetterBinding(
            @Qualifier("reconciliationDeadLetterQueue") Queue deadLetterQueue,
            @Qualifier("reconciliationDeadLetterExchange") DirectExchange deadLetterExchange,
            ReconciliationEventProperties properties) {
        return BindingBuilder.bind(deadLetterQueue).to(deadLetterExchange)
                .with(properties.deadLetterRoutingKey());
    }
}
