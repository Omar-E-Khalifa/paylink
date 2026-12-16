package com.uni.paylink.notification.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Externalized retry settings for notification delivery (FR-23, HC-05).
 *
 * @param maxRetries   maximum delivery attempts before marking {@code UNDELIVERED}
 * @param retryDelayMs delay in milliseconds between retry attempts
 */
@ConfigurationProperties(prefix = "paylink.notifications")
public record NotificationProperties(int maxRetries, long retryDelayMs) {

    public NotificationProperties {
        if (maxRetries <= 0) {
            maxRetries = 3;
        }
        if (retryDelayMs < 0) {
            retryDelayMs = 0;
        }
    }
}
