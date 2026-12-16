package com.uni.paylink.fees.dto;

import com.uni.paylink.Money;
import com.uni.paylink.fees.entity.LimitRuleChange;
import java.time.Instant;
import java.util.UUID;

/** One saved limit change (US-21). {@code oldDailyLimit} is null for the seeded baseline. */
public record LimitRuleChangeView(
        UUID id,
        String verificationLevel,
        Money oldDailyLimit,
        Money newDailyLimit,
        UUID changedBy,
        Instant changedAt) {

    public static LimitRuleChangeView of(LimitRuleChange change) {
        return new LimitRuleChangeView(change.getId(), change.getVerificationLevel(),
                change.getOldDailyLimit() == null ? null : new Money(change.getOldDailyLimit()),
                new Money(change.getNewDailyLimit()), change.getChangedBy(), change.getChangedAt());
    }
}
