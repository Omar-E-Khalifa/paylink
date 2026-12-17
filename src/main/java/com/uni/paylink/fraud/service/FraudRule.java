package com.uni.paylink.fraud.service;

import com.uni.paylink.FraudCheckService.Command;
import com.uni.paylink.FraudCheckService.Decision;
import java.util.Objects;
import java.util.Optional;

/**
 * One link in the Chain of Responsibility for fraud checks (FR-18, FR-19, US-24, US-31, US-27).
 *
 * <p>A rule returns a denial to stop the chain, or {@link Optional#empty()} to pass the command
 * to the next rule. The chain is assembled once in {@code FraudConfig}, so the order is explicit
 * and the rules do not know about each other.
 */
public abstract class FraudRule {

    private FraudRule next;

    /** Links this rule to the next one and returns that next rule for fluent assembly. */
    public final FraudRule linkWith(FraudRule nextRule) {
        this.next = Objects.requireNonNull(nextRule, "nextRule");
        return nextRule;
    }

    /** Evaluates this rule; if it passes, delegates to the next link (or allows at the end). */
    public final Decision check(Command command) {
        Objects.requireNonNull(command, "command");
        Optional<Decision> denial = evaluate(command);
        if (denial.isPresent()) {
            return denial.get();
        }
        return next == null ? Decision.allow() : next.check(command);
    }

    protected abstract Optional<Decision> evaluate(Command command);
}
