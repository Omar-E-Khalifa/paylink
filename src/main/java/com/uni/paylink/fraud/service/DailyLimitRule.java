package com.uni.paylink.fraud.service;

import com.uni.paylink.FraudCheckService.Command;
import com.uni.paylink.FraudCheckService.Decision;
import com.uni.paylink.Money;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.fees.service.LimitService;
import java.util.Optional;

/**
 * FR-18 / US-24: the payment total plus what the customer already spent today must not exceed
 * the daily limit configured for the customer's verification level (Basic 5,000; Verified
 * 30,000 by default, changeable by an admin through LimitService without a deployment).
 */
final class DailyLimitRule extends FraudRule {

    private final AccountService accounts;
    private final LimitService limits;

    DailyLimitRule(AccountService accounts, LimitService limits) {
        this.accounts = accounts;
        this.limits = limits;
    }

    @Override
    protected Optional<Decision> evaluate(Command command) {
        UserView customer = accounts.me(command.customerId());
        String level = customer.verificationLevel();
        if (level == null || level.isBlank()) {
            return Optional.of(Decision.deny("DAILY_LIMIT_EXCEEDED",
                    "Daily limit unavailable: the account has no verification level"));
        }
        Money limit = limits.dailyLimit(level);
        Money projected = command.spentToday().add(command.amount());
        if (!projected.isGreaterThan(limit)) {
            return Optional.empty();
        }
        String reason = "Daily limit exceeded for " + level + ": " + plain(projected)
                + " EGP would exceed the " + plain(limit) + " EGP daily limit";
        return Optional.of(Decision.deny("DAILY_LIMIT_EXCEEDED", reason));
    }

    private static String plain(Money money) {
        return money.amount().toPlainString();
    }
}
