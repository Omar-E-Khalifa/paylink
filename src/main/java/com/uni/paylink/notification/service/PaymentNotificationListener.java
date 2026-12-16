package com.uni.paylink.notification.service;

import com.uni.paylink.PaymentEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Observer listening to {@link PaymentEvent} instances after transaction commit (ADR-0002).
 *
 * <p>{@code fallbackExecution = true} ensures notifications still fire when events are published
 * outside an active Spring-managed transaction (e.g. unit/integration test harnesses).
 */
@Component
public class PaymentNotificationListener {

    private final NotificationService notifications;

    public PaymentNotificationListener(NotificationService notifications) {
        this.notifications = notifications;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPaymentEvent(PaymentEvent event) {
        notifications.handlePaymentEvent(event);
    }
}
