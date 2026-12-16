package com.uni.paylink;

import java.time.Instant;
import java.util.UUID;

/**
 * Published after a payment fails and its hold is released.
 *
 * @param paymentId      the failed payment
 * @param reference      the customer-facing payment reference
 * @param customerId     the paying customer
 * @param billerCode     the biller code, e.g. {@code AQUACO}
 * @param failureCode    the machine-readable failure code
 * @param failureMessage the human-readable failure message
 * @param billAmount     the bill amount that was requested
 * @param occurredAt     the failure instant
 */
public record PaymentFailedEvent(
        UUID paymentId,
        String reference,
        UUID customerId,
        String billerCode,
        String failureCode,
        String failureMessage,
        Money billAmount,
        Instant occurredAt) implements PaymentEvent {
}
