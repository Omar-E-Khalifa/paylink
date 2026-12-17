package com.uni.paylink.notification.service;

import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.PaymentFailedEvent;
import com.uni.paylink.notification.enums.NotificationChannel;
import org.springframework.stereotype.Component;

/**
 * Renders channel-specific SMS, Email, and Push templates for payment lifecycle events (FR-22).
 */
@Component
public class NotificationTemplateRenderer {

    /**
     * Rendered subject and body pair.
     */
    public record RenderedMessage(String subject, String body) {
    }

    public RenderedMessage renderCompleted(
            PaymentCompletedEvent event, NotificationChannel channel) {
        return switch (channel) {
            case SMS -> new RenderedMessage(
                    null,
                    "PayLink: Payment " + event.reference() + " to " + event.billerCode()
                            + " (" + event.serviceCode() + ") for " + event.totalAmount()
                            + " EGP succeeded.");
            case EMAIL -> new RenderedMessage(
                    "PayLink Receipt — " + event.reference(),
                    "Your payment " + event.reference() + " to " + event.billerCode()
                            + " (" + event.serviceCode() + ") has completed. Bill: "
                            + event.billAmount() + " EGP, Fee: " + event.fee()
                            + " EGP, Total: " + event.totalAmount() + " EGP.");
            case PUSH -> new RenderedMessage(
                    "Payment Completed",
                    event.billerCode() + " bill paid: " + event.totalAmount()
                            + " EGP (Ref: " + event.reference() + ").");
        };
    }

    public RenderedMessage renderFailed(
            PaymentFailedEvent event, NotificationChannel channel) {
        return switch (channel) {
            case SMS -> new RenderedMessage(
                    null,
                    "PayLink: Payment " + event.reference() + " to " + event.billerCode()
                            + " failed (" + event.failureCode() + ": " + event.failureMessage()
                            + "). Any held funds have been released.");
            case EMAIL -> new RenderedMessage(
                    "PayLink Payment Failed — " + event.reference(),
                    "Your payment " + event.reference() + " to " + event.billerCode()
                            + " for " + event.billAmount() + " EGP failed ("
                            + event.failureCode() + ": " + event.failureMessage()
                            + "). Any held funds have been released to your wallet.");
            case PUSH -> new RenderedMessage(
                    "Payment Failed",
                    event.billerCode() + " payment (" + event.reference() + ") failed: "
                            + event.failureMessage() + ". Funds released.");
        };
    }
}
