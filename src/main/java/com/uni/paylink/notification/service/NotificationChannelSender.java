package com.uni.paylink.notification.service;

/**
 * Outbound delivery port for SMS, Email, and Push gateways (FR-22, HC-05).
 */
public interface NotificationChannelSender {

    /**
     * Dispatches a single rendered message to the target channel.
     *
     * @param channel   channel name ({@code SMS}, {@code EMAIL}, or {@code PUSH})
     * @param recipient phone number, email address, or user identifier
     * @param subject   optional subject (used for email and push)
     * @param body      rendered message body
     */
    void send(String channel, String recipient, String subject, String body);
}
