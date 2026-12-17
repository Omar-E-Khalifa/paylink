package com.uni.paylink.fraud.dto;

import com.uni.paylink.fraud.entity.AccountBlock;
import java.time.Instant;
import java.util.UUID;

/** Published view of an account block (US-27, FR-19). */
public record AccountBlockView(
        UUID id,
        UUID userId,
        String rule,
        String reason,
        Instant blockedAt,
        Instant blockedUntil,
        UUID blockedBy,
        Instant liftedAt,
        UUID liftedBy) {

    public static AccountBlockView of(AccountBlock block) {
        return new AccountBlockView(
                block.getId(),
                block.getUserId(),
                block.getRule(),
                block.getReason(),
                block.getBlockedAt(),
                block.getBlockedUntil(),
                block.getBlockedBy(),
                block.getLiftedAt(),
                block.getLiftedBy());
    }
}
