package com.uni.paylink;

import java.time.Instant;
import java.util.UUID;

/**
 * Shared-kernel event published when a payment reaches a final success or failure outcome.
 *
 * <p>Events are published after the payment transaction commits (ADR-0002) so a rolled-back
 * payment never emits {@code completed}. Consumers such as Notifications must be idempotent
 * because the in-process publisher is replaced by a broker in ADR-0004.
 */
public sealed interface PaymentEvent permits PaymentCompletedEvent, PaymentFailedEvent {

    UUID paymentId();

    String reference();

    UUID customerId();

    Instant occurredAt();
}
