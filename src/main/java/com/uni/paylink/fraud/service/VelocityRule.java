package com.uni.paylink.fraud.service;

import com.uni.paylink.FraudCheckService.Command;
import com.uni.paylink.FraudCheckService.Decision;
import com.uni.paylink.fraud.entity.AccountBlock;
import com.uni.paylink.fraud.repository.AccountBlockRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * FR-19 / US-31: five attempts in 60 seconds make the sixth attempt rejected and block the
 * account for ten minutes. {@code recentPaymentCount} is the number of attempts already started
 * in the 60-second window before this one, so the threshold is five.
 */
final class VelocityRule extends FraudRule {

    static final int MAX_ATTEMPTS_IN_WINDOW = 5;
    static final Duration BLOCK_DURATION = Duration.ofMinutes(10);
    static final String REASON = "More than 5 payments in 60 seconds";

    private final AccountBlockRepository blocks;

    VelocityRule(AccountBlockRepository blocks) {
        this.blocks = blocks;
    }

    @Override
    protected Optional<Decision> evaluate(Command command) {
        if (command.recentPaymentCount() < MAX_ATTEMPTS_IN_WINDOW) {
            return Optional.empty();
        }
        Instant at = command.requestedAt();
        Instant until = at.plus(BLOCK_DURATION);
        blocks.save(AccountBlock.velocity(command.customerId(), REASON, at, until));
        return Optional.of(Decision.block("VELOCITY",
                REASON + "; account blocked until " + until, until));
    }
}
