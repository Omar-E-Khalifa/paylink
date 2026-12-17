package com.uni.paylink.notification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Default in-process gateway stub that logs outbound SMS, Email, and Push deliveries.
 */
@Component
public class LoggingNotificationChannelSender implements NotificationChannelSender {

    private static final Logger LOG = LoggerFactory.getLogger(LoggingNotificationChannelSender.class);

    @Override
    public void send(String channel, String recipient, String subject, String body) {
        LOG.info("Dispatched {} notification to {} [subject={}]: {}",
                channel, recipient, subject, body);
    }
}
