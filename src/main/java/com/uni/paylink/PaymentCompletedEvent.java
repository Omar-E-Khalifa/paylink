package com.uni.paylink;

import java.time.Instant;
import java.util.UUID;

/**
 * Published after a payment completes and its hold is captured.
 *
 * @param paymentId   the completed payment
 * @param reference   the customer-facing payment reference
 * @param customerId  the paying customer
 * @param agentId     the agent that initiated the payment, or {@code null}
 * @param billerCode  the biller code, e.g. {@code ELECTROCO}
 * @param serviceCode the biller service code
 * @param billAmount  the bill amount before the fee
 * @param fee         the fee charged on top of the bill
 * @param totalAmount bill amount plus fee
 * @param occurredAt  the completion instant
 */
public record PaymentCompletedEvent(
        UUID paymentId,
        String reference,
        UUID customerId,
        UUID agentId,
        String billerCode,
        String serviceCode,
        Money billAmount,
        Money fee,
        Money totalAmount,
        Instant occurredAt) implements PaymentEvent {
}
