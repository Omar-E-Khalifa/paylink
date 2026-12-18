package com.uni.paylink.notification.messaging;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.uni.paylink.Money;
import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.notification.service.NotificationService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import tools.jackson.databind.json.JsonMapper;

class RabbitPaymentEventListenerTest {

    private final NotificationService notifications = mock(NotificationService.class);
    private final PaymentEventCodec codec = new PaymentEventCodec(JsonMapper.builder().build());
    private final RabbitPaymentEventListener listener =
            new RabbitPaymentEventListener(codec, notifications);

    @Test
    void forwardsBrokerMessageToNotificationService() {
        PaymentCompletedEvent event = completed();
        Message message = new Message(codec.encode(event), new MessageProperties());

        listener.onPaymentEvent(message);

        verify(notifications).handlePaymentEvent(event);
    }

    @Test
    void duplicateDeliveryIsDelegatedToTheIdempotentNotificationService() {
        PaymentCompletedEvent event = completed();
        Message message = new Message(codec.encode(event), new MessageProperties());

        listener.onPaymentEvent(message);
        listener.onPaymentEvent(message);

        verify(notifications, times(2)).handlePaymentEvent(event);
    }

    @Test
    void malformedMessageIsRejectedWithoutTouchingNotifications() {
        Message malformed = new Message("not json".getBytes(StandardCharsets.UTF_8),
                new MessageProperties());

        assertThrows(IllegalArgumentException.class, () -> listener.onPaymentEvent(malformed));
        verifyNoInteractions(notifications);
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
}
