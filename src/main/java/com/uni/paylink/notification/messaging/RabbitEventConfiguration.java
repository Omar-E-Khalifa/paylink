package com.uni.paylink.notification.messaging;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Declares the durable RabbitMQ exchange, notification queue and dead-letter route used by the
 * broker-backed event flow (ADR-0004). Active only under the {@code rabbit} profile.
 */
@Configuration
@Profile("rabbit")
@EnableConfigurationProperties(RabbitEventProperties.class)
public class RabbitEventConfiguration {

    @Bean
    public Declarables paymentEventTopology(RabbitEventProperties properties) {
        DirectExchange exchange = new DirectExchange(properties.exchange(), true, false);
        DirectExchange deadLetterExchange =
                new DirectExchange(properties.deadLetterExchange(), true, false);
        Queue queue = QueueBuilder.durable(properties.queue())
                .deadLetterExchange(properties.deadLetterExchange())
                .deadLetterRoutingKey(properties.deadLetterRoutingKey())
                .build();
        Queue deadLetterQueue = QueueBuilder.durable(properties.deadLetterQueue()).build();
        return new Declarables(
                exchange,
                deadLetterExchange,
                queue,
                deadLetterQueue,
                BindingBuilder.bind(queue).to(exchange).with(properties.completedKey()),
                BindingBuilder.bind(queue).to(exchange).with(properties.failedKey()),
                BindingBuilder.bind(deadLetterQueue).to(deadLetterExchange)
                        .with(properties.deadLetterRoutingKey()));
    }
}
