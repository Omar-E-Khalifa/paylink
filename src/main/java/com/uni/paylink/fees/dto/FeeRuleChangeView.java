package com.uni.paylink.fees.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * One saved fee change (US-21). {@code oldValues} is null for a created rule; both snapshots are
 * the rule as JSON, so the history stays readable after a strategy change.
 */
public record FeeRuleChangeView(
        UUID id,
        UUID feeRuleId,
        String serviceCode,
        String action,
        Map<String, Object> oldValues,
        Map<String, Object> newValues,
        UUID changedBy,
        Instant changedAt) {
}
