package com.uni.paylink.fees.service;

import com.uni.paylink.Money;
import com.uni.paylink.fees.dto.LimitRuleChangeView;
import com.uni.paylink.fees.dto.LimitRuleView;
import com.uni.paylink.fees.entity.LimitRule;
import com.uni.paylink.fees.entity.LimitRuleChange;
import com.uni.paylink.fees.repository.LimitRuleChangeRepository;
import com.uni.paylink.fees.repository.LimitRuleRepository;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Daily payment limits per verification level (US-05, US-21).
 *
 * <p>Configuration, not code: Payment Processing asks {@link #dailyLimit(String)} with the level it
 * has on the customer, and the admin changes the number without a deployment. Every change is
 * written to {@code limit_rule_changes} in the same transaction, so a limit can never move without
 * a trace.
 *
 * <p>The level is a string because accounts publishes {@code verificationLevel} as a string in
 * {@code UserView} and keeps its enum module-private.
 */
@Service
@Transactional(readOnly = true)
public class LimitService {

    private final LimitRuleRepository limits;
    private final LimitRuleChangeRepository history;

    public LimitService(LimitRuleRepository limits, LimitRuleChangeRepository history) {
        this.limits = limits;
        this.history = history;
    }

    /** The daily limit of a level, e.g. 5,000.00 for BASIC. */
    public Money dailyLimit(String verificationLevel) {
        return new Money(load(verificationLevel).getDailyLimit());
    }

    public List<LimitRuleView> allLimits() {
        return limits.findAll().stream()
                .sorted(Comparator.comparing(LimitRule::getVerificationLevel))
                .map(LimitRuleView::of)
                .toList();
    }

    @Transactional
    public LimitRuleView update(String verificationLevel, BigDecimal dailyLimit, UUID actorId) {
        LimitRule rule = load(verificationLevel);
        Money newLimit = moneyOf(dailyLimit);
        BigDecimal before = rule.getDailyLimit();
        rule.update(newLimit.amount(), actorId);
        history.save(LimitRuleChange.of(rule.getVerificationLevel(), before, newLimit.amount(),
                actorId));
        return LimitRuleView.of(rule);
    }

    public List<LimitRuleChangeView> changes(String verificationLevel) {
        return history.findByVerificationLevelOrderByChangedAtDesc(normalize(verificationLevel))
                .stream()
                .map(LimitRuleChangeView::of)
                .toList();
    }

    private LimitRule load(String verificationLevel) {
        return limits.findById(normalize(verificationLevel))
                .orElseThrow(() -> new UnknownLimitException(verificationLevel));
    }

    private static Money moneyOf(BigDecimal dailyLimit) {
        Objects.requireNonNull(dailyLimit, "dailyLimit");
        Money money = new Money(dailyLimit);
        if (!money.isPositive()) {
            throw new InvalidLimitException("The daily limit must be greater than 0");
        }
        return money;
    }

    private static String normalize(String verificationLevel) {
        Objects.requireNonNull(verificationLevel, "verificationLevel");
        return verificationLevel.trim().toUpperCase(Locale.ROOT);
    }
}
