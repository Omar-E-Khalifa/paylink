package com.uni.paylink.notification.repository;

import com.uni.paylink.notification.entity.Notification;
import com.uni.paylink.notification.enums.NotificationChannel;
import com.uni.paylink.notification.enums.NotificationStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persistence port for {@link Notification} records (module-private per ADR-0001).
 */
public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    boolean existsByPaymentIdAndEventTypeAndChannel(
            UUID paymentId, String eventType, NotificationChannel channel);

    List<Notification> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);

    List<Notification> findByPaymentIdOrderByCreatedAtDesc(UUID paymentId);

    List<Notification> findByStatusOrderByCreatedAtDesc(NotificationStatus status);
}
