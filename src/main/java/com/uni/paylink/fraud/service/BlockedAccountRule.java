package com.uni.paylink.fraud.service;

import com.uni.paylink.FraudCheckService.Command;
import com.uni.paylink.FraudCheckService.Decision;
import com.uni.paylink.fraud.entity.AccountBlock;
import com.uni.paylink.fraud.repository.AccountBlockRepository;
import java.util.Optional;

/**
 * First rule: an account with a live support or velocity block cannot pay (US-27, FR-19).
 *
 * <p>The lookup is scoped to the instant in the command, so an expired ten-minute velocity
 * block stops applying without a background job.
 */
final class BlockedAccountRule extends FraudRule {

    private final AccountBlockRepository blocks;

    BlockedAccountRule(AccountBlockRepository blocks) {
        this.blocks = blocks;
    }

    @Override
    protected Optional<Decision> evaluate(Command command) {
        return blocks.findActive(command.customerId(), command.requestedAt()).stream()
                .findFirst()
                .map(block -> Decision.block("ACCOUNT_BLOCKED", message(block),
                        block.getBlockedUntil()));
    }

    private static String message(AccountBlock block) {
        if (block.getBlockedUntil() == null) {
            return "Account is blocked until support unblocks it: " + block.getReason();
        }
        return "Account is blocked until " + block.getBlockedUntil() + ": " + block.getReason();
    }
}
