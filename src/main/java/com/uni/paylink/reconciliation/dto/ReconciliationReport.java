package com.uni.paylink.reconciliation.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Outcome of one settlement comparison run (US-25, HC-07). */
public record ReconciliationReport(
        UUID id,
        String billerCode,
        String status,
        Instant startedAt,
        Instant finishedAt,
        int settlementRecords,
        int matched,
        int discrepancies,
        int capturedUnknown,
        int refundedUnknown,
        String error,
        List<ReconciliationDiffView> diffs) {

    public ReconciliationReport {
        diffs = List.copyOf(diffs);
    }
}
