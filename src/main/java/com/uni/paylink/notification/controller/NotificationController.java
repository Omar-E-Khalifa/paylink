package com.uni.paylink.notification.controller;

import com.uni.paylink.notification.dto.NotificationView;
import com.uni.paylink.notification.service.NotificationService;
import com.uni.paylink.web.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for viewing and retrying customer notifications (FR-22, FR-23).
 */
@RestController
@RequestMapping("/api")
public class NotificationController {

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping("/notifications/me")
    @Operation(summary = "List notifications for the authenticated user")
    public List<NotificationView> myNotifications(Authentication authentication) {
        return notifications.forCustomer(CurrentUser.id(authentication));
    }

    @GetMapping("/notifications/payment/{paymentId}")
    @Operation(summary = "List notifications for a specific payment")
    public List<NotificationView> byPayment(
            @PathVariable UUID paymentId, Authentication authentication) {
        UUID callerId = CurrentUser.id(authentication);
        boolean privileged = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())
                        || "ROLE_SUPPORT".equals(a.getAuthority()));
        List<NotificationView> all = notifications.forPayment(paymentId);
        if (privileged) {
            return all;
        }
        return all.stream().filter(n -> n.customerId().equals(callerId)).toList();
    }

    @GetMapping("/admin/notifications")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List all notifications, optionally filtered by status")
    public List<NotificationView> listAll(@RequestParam(required = false) String status) {
        return notifications.listAll(status);
    }

    @PostMapping("/admin/notifications/{id}/retry")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Retry delivery of a failed or undelivered notification")
    public NotificationView retry(@PathVariable UUID id) {
        return notifications.retry(id);
    }
}
