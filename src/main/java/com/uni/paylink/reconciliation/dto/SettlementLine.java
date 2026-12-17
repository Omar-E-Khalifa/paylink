package com.uni.paylink.reconciliation.dto;

import java.math.BigDecimal;
import java.time.Instant;

/** One parsed line of a biller's settlement CSV file. */
public record SettlementLine(
        String reference,
        String billerReference,
        String accountIdentifier,
        BigDecimal amount,
        Instant paidAt) {
}
