package com.uni.paylink.notification.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.uni.paylink.EventPublisher;
import com.uni.paylink.Money;
import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.PaymentFailedEvent;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.notification.dto.NotificationView;
import com.uni.paylink.support.DatabaseTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Integration tests for {@code V2_9__notifications.sql}, {@link EventPublisher} Observer
 * delivery across SMS/Email/Push, idempotency, and 3x retry exhaustion -> {@code UNDELIVERED}.
 */
class NotificationServiceTest extends DatabaseTest {

    @Autowired
    private EventPublisher publisher;

    @Autowired
    private NotificationService notifications;

    @Autowired
    private AccountService accounts;

    @MockitoBean
    private NotificationChannelSender sender;

    @Test
    void completedEventDeliversSmsEmailAndPushIdempotently() {
        doNothing().when(sender).send(anyString(), anyString(), anyString(), anyString());
        UserView customer = registerCustomer("Notify Ok");
        UUID paymentId = UUID.randomUUID();
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                paymentId,
                "PAY-1001",
                customer.id(),
                null,
                "ELECTROCO",
                "ELECTRICITY",
                new Money(new BigDecimal("100.00")),
                new Money(new BigDecimal("2.50")),
                new Money(new BigDecimal("102.50")),
                Instant.now());

        publisher.publish(event);
        // Duplicate delivery of the same event must be ignored idempotently.
        publisher.publish(event);

        List<NotificationView> saved = notifications.forPayment(paymentId);
        assertEquals(3, saved.size());
        assertTrue(saved.stream().allMatch(n -> "SENT".equals(n.status())));
        assertTrue(saved.stream().anyMatch(n -> "SMS".equals(n.channel())
                && n.body().contains("PAY-1001")));
        assertTrue(saved.stream().anyMatch(n -> "EMAIL".equals(n.channel())
                && customer.email().equals(n.recipient())));
        assertTrue(saved.stream().anyMatch(n -> "PUSH".equals(n.channel())));
        verify(sender, times(1)).send(eq("SMS"), eq(customer.phone()),
                eq(null), anyString());
    }

    @Test
    void failingSmsGatewayRetriesThreeTimesAndMarksUndeliveredWithoutBlockingOthers() {
        doNothing().when(sender).send(eq("EMAIL"), anyString(), anyString(), anyString());
        doNothing().when(sender).send(eq("PUSH"), anyString(), anyString(), anyString());
        doThrow(new IllegalStateException("SMS gateway timeout"))
                .when(sender).send(eq("SMS"), anyString(), eq(null), anyString());

        UserView customer = registerCustomer("Notify Fail");
        UUID paymentId = UUID.randomUUID();
        PaymentFailedEvent event = new PaymentFailedEvent(
                paymentId,
                "PAY-FAIL-1",
                customer.id(),
                "AQUACO",
                "BILL_OVERPAID",
                "Amount exceeds due bill",
                new Money(new BigDecimal("250.00")),
                Instant.now());

        publisher.publish(event);

        List<NotificationView> saved = notifications.forPayment(paymentId);
        assertEquals(3, saved.size());

        NotificationView sms = saved.stream()
                .filter(n -> "SMS".equals(n.channel()))
                .findFirst()
                .orElseThrow();
        assertEquals("UNDELIVERED", sms.status());
        assertEquals(3, sms.retryCount());
        assertNotNull(sms.lastError());
        assertTrue(sms.lastError().contains("SMS gateway timeout"));
        verify(sender, times(3)).send(eq("SMS"), eq(customer.phone()),
                eq(null), anyString());

        assertTrue(saved.stream()
                .filter(n -> !"SMS".equals(n.channel()))
                .allMatch(n -> "SENT".equals(n.status())));
    }

    private UserView registerCustomer(String name) {
        String suffix = String.format("%08d",
                Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L));
        return accounts.register(new RegisterRequest(
                name,
                "notify-" + UUID.randomUUID() + "@example.com",
                "+2010" + suffix,
                "password123"));
    }
}
