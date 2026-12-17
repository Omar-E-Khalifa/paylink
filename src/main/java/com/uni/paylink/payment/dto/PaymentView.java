package com.uni.paylink.payment.dto;

import com.uni.paylink.Money;
import java.time.Instant;
import java.util.UUID;

/**
 * A payment as its owner sees it. {@code message} is the customer-facing sentence for the current
 * status, e.g. that an Unknown payment is still being processed (HC-02).
 */
public record PaymentView(
        UUID id,
        String reference,
        String status,
        String billerCode,
        String serviceCode,
        String accountIdentifier,
        Money billAmount,
        Money fee,
        Money totalAmount,
        String billerReference,
        String failureCode,
        String failureMessage,
        String message,
        Instant createdAt,
        Instant completedAt) {
}
