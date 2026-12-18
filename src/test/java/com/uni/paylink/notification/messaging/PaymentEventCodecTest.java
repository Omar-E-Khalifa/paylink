package com.uni.paylink.notification.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.uni.paylink.Money;
import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.PaymentEvent;
import com.uni.paylink.PaymentFailedEvent;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class PaymentEventCodecTest {

    private final PaymentEventCodec codec = new PaymentEventCodec(JsonMapper.builder().build());

    @Test
    void completedEventRoundTripsThroughJson() {
        PaymentCompletedEvent event = completed();

        byte[] encoded = codec.encode(event);

        PaymentEvent decoded = codec.decode(encoded);
        PaymentCompletedEvent completed = assertInstanceOf(PaymentCompletedEvent.class, decoded);
        assertEquals(event, completed);
    }

    @Test
    void failedEventRoundTripsThroughJson() {
        PaymentFailedEvent event = failed();

        byte[] encoded = codec.encode(event);

        PaymentEvent decoded = codec.decode(encoded);
        PaymentFailedEvent failed = assertInstanceOf(PaymentFailedEvent.class, decoded);
        assertEquals(event, failed);
    }

    @Test
    void routingKeySeparatesCompletedAndFailedOutcomes() {
        assertEquals("payment.completed", codec.routingKey(completed()));
        assertEquals("payment.failed", codec.routingKey(failed()));
    }

    @Test
    void unknownEventTypeIsRejected() {
        byte[] body = "{\"eventType\":\"PAYMENT_UNKNOWN\",\"payload\":{}}"
                .getBytes(StandardCharsets.UTF_8);

        assertThrows(IllegalArgumentException.class, () -> codec.decode(body));
    }

    @Test
    void invalidJsonIsRejected() {
        byte[] body = "not json".getBytes(StandardCharsets.UTF_8);

        assertThrows(IllegalArgumentException.class, () -> codec.decode(body));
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
