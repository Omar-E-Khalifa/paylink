package com.uni.paylink.payment.dto;

import java.time.Instant;

/** One line of a payment's history (US-15): from, to, who caused it, why and when. */
public record StatusChangeView(
        String fromStatus,
        String toStatus,
        String source,
        String reason,
        Instant at) {
}
