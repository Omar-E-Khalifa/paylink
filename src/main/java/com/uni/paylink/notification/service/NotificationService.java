package com.uni.paylink.notification.service;

import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.PaymentEvent;
import com.uni.paylink.PaymentFailedEvent;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.notification.dto.NotificationView;
import com.uni.paylink.notification.entity.Notification;
import com.uni.paylink.notification.enums.NotificationChannel;
import com.uni.paylink.notification.enums.NotificationStatus;
import com.uni.paylink.notification.repository.NotificationRepository;
import com.uni.paylink.notification.service.NotificationTemplateRenderer.RenderedMessage;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orchestrates idempotent rendering, persistence, and retry-backed delivery of customer
 * notifications across SMS, Email, and Push channels (FR-22, FR-23, HC-05).
 */
@Service
@EnableConfigurationProperties(NotificationProperties.class)
public class NotificationService {

    private static final String EVENT_COMPLETED = "PAYMENT_COMPLETED";
    private static final String EVENT_FAILED = "PAYMENT_FAILED";

    private final NotificationRepository repository;
    private final NotificationTemplateRenderer renderer;
    private final NotificationChannelSender sender;
    private final AccountService accounts;
    private final NotificationProperties properties;
    private final Clock clock;

    public NotificationService(
            NotificationRepository repository,
            NotificationTemplateRenderer renderer,
            NotificationChannelSender sender,
            AccountService accounts,
            NotificationProperties properties,
            Clock clock) {
        this.repository = repository;
        this.renderer = renderer;
        this.sender = sender;
        this.accounts = accounts;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Handles a payment lifecycle event idempotently in its own transaction so delivery
     * failures never roll back a completed payment (HC-05, ADR-0002).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<NotificationView> handlePaymentEvent(PaymentEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        String eventType = event instanceof PaymentCompletedEvent ? EVENT_COMPLETED : EVENT_FAILED;
        UserView customer = loadCustomer(event.customerId());

        List<NotificationView> results = new ArrayList<>();
        for (NotificationChannel channel : NotificationChannel.values()) {
            if (repository.existsByPaymentIdAndEventTypeAndChannel(
                    event.paymentId(), eventType, channel)) {
                continue;
            }
            RenderedMessage rendered = render(event, channel);
            String recipient = resolveRecipient(customer, event.customerId(), channel);
            Notification notification = Notification.pending(
                    event.paymentId(),
                    event.customerId(),
                    eventType,
                    channel,
                    recipient,
                    rendered.subject(),
                    rendered.body(),
                    clock.instant());
            deliverWithRetries(notification);
            results.add(NotificationView.of(repository.save(notification)));
        }
        return results;
    }

    @Transactional(readOnly = true)
    public List<NotificationView> forCustomer(UUID customerId) {
        return repository.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .map(NotificationView::of)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<NotificationView> forPayment(UUID paymentId) {
        return repository.findByPaymentIdOrderByCreatedAtDesc(paymentId).stream()
                .map(NotificationView::of)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<NotificationView> listAll(String status) {
        List<Notification> rows = (status == null || status.isBlank())
                ? repository.findAll()
                : repository.findByStatusOrderByCreatedAtDesc(NotificationStatus.valueOf(status));
        return rows.stream().map(NotificationView::of).toList();
    }

    @Transactional
    public NotificationView retry(UUID notificationId) {
        Notification notification = repository.findById(notificationId)
                .orElseThrow(() -> new NoSuchElementException(
                        "Notification not found: " + notificationId));
        if (notification.getStatus() == NotificationStatus.SENT) {
            return NotificationView.of(notification);
        }
        deliverWithRetries(notification);
        return NotificationView.of(repository.save(notification));
    }

    private void deliverWithRetries(Notification notification) {
        int maxRetries = properties.maxRetries();
        long delayMs = properties.retryDelayMs();
        while (notification.getStatus() != NotificationStatus.SENT
                && notification.getRetryCount() < maxRetries) {
            try {
                sender.send(
                        notification.getChannel().name(),
                        notification.getRecipient(),
                        notification.getSubject(),
                        notification.getBody());
                notification.markSent(clock.instant());
                return;
            } catch (RuntimeException ex) {
                Instant nextRetry = clock.instant().plusMillis(delayMs);
                notification.recordAttemptFailure(ex.getMessage(), maxRetries, nextRetry);
                if (notification.getStatus() == NotificationStatus.FAILED && delayMs > 0) {
                    pauseBeforeRetry(delayMs);
                }
            }
        }
    }

    private RenderedMessage render(PaymentEvent event, NotificationChannel channel) {
        if (event instanceof PaymentCompletedEvent completed) {
            return renderer.renderCompleted(completed, channel);
        }
        if (event instanceof PaymentFailedEvent failed) {
            return renderer.renderFailed(failed, channel);
        }
        throw new IllegalArgumentException("Unsupported payment event: " + event.getClass());
    }

    private UserView loadCustomer(UUID customerId) {
        try {
            return accounts.me(customerId);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String resolveRecipient(
            UserView customer, UUID customerId, NotificationChannel channel) {
        if (customer == null) {
            return customerId.toString();
        }
        return switch (channel) {
            case SMS -> customer.phone() != null && !customer.phone().isBlank()
                    ? customer.phone() : customerId.toString();
            case EMAIL -> customer.email() != null && !customer.email().isBlank()
                    ? customer.email() : customerId.toString();
            case PUSH -> customerId.toString();
        };
    }

    private static void pauseBeforeRetry(long delayMs) {
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
