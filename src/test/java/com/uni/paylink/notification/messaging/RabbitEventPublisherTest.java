package com.uni.paylink.notification.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.uni.paylink.Money;
import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.PaymentFailedEvent;
import com.uni.paylink.notification.service.NotificationService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

class RabbitEventPublisherTest {

    private static final RabbitEventProperties PROPERTIES = new RabbitEventProperties(
            "paylink.payment.events",
            "payment.completed",
            "payment.failed",
            "paylink.notifications.payment-events",
            "paylink.payment.events.dlx",
            "paylink.notifications.payment-events.dlq",
            "payment-events.dead");

    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final PaymentEventCodec codec = new PaymentEventCodec(JsonMapper.builder().build());
    private final RabbitEventPublisher publisher =
            new RabbitEventPublisher(rabbit, codec, notifications, PROPERTIES);

    @Test
    void publishesCompletedEventAsPersistentJsonMessage() {
        PaymentCompletedEvent event = completed();

        publisher.publish(event);

        ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
        verify(rabbit).send(eq(PROPERTIES.exchange()), eq(PROPERTIES.completedKey()), sent.capture());
        Message message = sent.getValue();
        assertEquals(MessageProperties.CONTENT_TYPE_JSON, message.getMessageProperties().getContentType());
        assertEquals(MessageDeliveryMode.PERSISTENT, message.getMessageProperties().getDeliveryMode());
        assertNotNull(message.getMessageProperties().getMessageId());
        assertEquals(event, codec.decode(message.getBody()));
        verifyNoInteractions(notifications);
    }

    @Test
    void publishesFailedEventWithFailedRoutingKey() {
        PaymentFailedEvent event = failed();

        publisher.publish(event);

        ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
        verify(rabbit).send(eq(PROPERTIES.exchange()), eq(PROPERTIES.failedKey()), sent.capture());
        assertEquals(event, codec.decode(sent.getValue().getBody()));
        verifyNoInteractions(notifications);
    }

    @Test
    void waitsForCommitBeforeSending() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            publisher.publish(completed());
            verifyNoInteractions(rabbit);

            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(TransactionSynchronization::afterCommit);

            verify(rabbit).send(eq(PROPERTIES.exchange()), eq(PROPERTIES.completedKey()),
                    any(Message.class));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void rolledBackTransactionDoesNotSend() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            publisher.publish(completed());

            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

            verifyNoInteractions(rabbit);
            verifyNoInteractions(notifications);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void fallsBackToInProcessDeliveryWhenBrokerIsUnavailable() {
        PaymentCompletedEvent event = completed();
        doThrow(new AmqpException("broker down"))
                .when(rabbit).send(anyString(), anyString(), any(Message.class));

        publisher.publish(event);

        verify(notifications).handlePaymentEvent(event);
    }

    @Test
    void fallbackFailureIsContained() {
        PaymentCompletedEvent event = completed();
        doThrow(new AmqpException("broker down"))
                .when(rabbit).send(anyString(), anyString(), any(Message.class));
        doThrow(new IllegalStateException("database down"))
                .when(notifications).handlePaymentEvent(event);

        publisher.publish(event);

        verify(notifications).handlePaymentEvent(event);
    }

    @Test
    void nullEventIsRejected() {
        assertThrows(NullPointerException.class, () -> publisher.publish(null));
    }

    private static PaymentCompletedEvent completed() {
        return new PaymentCompletedEvent(
                UUID.fromString("11111111-1111-1111-1111-111111111111"),
                "PL-COMPLETED-1",
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                null,
                "ELECTROCO",
                "ELECTRICITY",
                new Money(new BigDecimal("100.00")),
                new Money(new BigDecimal("2.50")),
                new Money(new BigDecimal("102.50")),
                Instant.parse("2026-12-17T10:15:30Z"));
    }

    private static PaymentFailedEvent failed() {
        return new PaymentFailedEvent(
                UUID.fromString("33333333-3333-3333-3333-333333333333"),
                "PL-FAILED-1",
                UUID.fromString("44444444-4444-4444-4444-444444444444"),
                "AQUACO",
                "BILL_OVERPAID",
                "Amount exceeds due bill",
                new Money(new BigDecimal("250.00")),
                Instant.parse("2026-12-17T11:00:00Z"));
    }
}
