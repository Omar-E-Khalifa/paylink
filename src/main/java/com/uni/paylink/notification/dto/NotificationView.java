package com.uni.paylink.notification.dto;

import com.uni.paylink.notification.entity.Notification;
import java.time.Instant;
import java.util.UUID;

/**
 * Public view of a notification record ({@code notification/dto} per ADR-0001).
 */
public record NotificationView(
        UUID id,
        UUID paymentId,
        UUID customerId,
        String channel,
        String eventType,
        String recipient,
        String subject,
        String body,
        String status,
        int retryCount,
        String lastError,
        Instant nextRetryAt,
        Instant createdAt,
        Instant sentAt) {

    public static NotificationView of(Notification notification) {
        return new NotificationView(
                notification.getId(),
                notification.getPaymentId(),
                notification.getCustomerId(),
                notification.getChannel().name(),
                notification.getEventType(),
                notification.getRecipient(),
                notification.getSubject(),
                notification.getBody(),
                notification.getStatus().name(),
                notification.getRetryCount(),
                notification.getLastError(),
                notification.getNextRetryAt(),
                notification.getCreatedAt(),
                notification.getSentAt());
    }
}
