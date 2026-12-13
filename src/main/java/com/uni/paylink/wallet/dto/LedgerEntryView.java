package com.uni.paylink.wallet.dto;

import com.uni.paylink.Money;
import com.uni.paylink.wallet.entity.LedgerEntryType;
import java.time.Instant;
import java.util.UUID;

/**
 * Read-only view of one ledger entry, used for transaction history (US-03).
 *
 * <p>{@code id} is the {@code BIGSERIAL} key of {@code ledger_entries}.
 */
public record LedgerEntryView(
        Long id,
        LedgerEntryType type,
        Money amount,
        String reason,
        UUID paymentId,
        Instant createdAt) {
}
