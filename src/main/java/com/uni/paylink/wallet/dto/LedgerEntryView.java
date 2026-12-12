package com.uni.paylink.wallet.dto;

import com.uni.paylink.Money;
import com.uni.paylink.wallet.entity.LedgerEntryType;
import java.time.Instant;
import java.util.UUID;

/**
 * Read-only view of one ledger entry, used for transaction history (US-03).
 *
 * <p>{@code id} is the {@code BIGSERIAL} key of {@code ledger_entries}. {@code status} is always
 * {@link #POSTED}: the ledger is append-only, so a row that exists has already been applied and
 * cannot be edited. The payment's own state (held, completed, failed) is Payment Processing's
 * business and is joined from there when the statement needs it.
 */
public record LedgerEntryView(
        Long id,
        LedgerEntryType type,
        Money amount,
        String reason,
        UUID paymentId,
        Instant createdAt,
        String status) {

    /** The only status an append-only ledger row can have. */
    public static final String POSTED = "POSTED";
}
