package com.uni.paylink.fees.service;

import com.uni.paylink.Money;
import com.uni.paylink.fees.dto.FeeQuote;
import com.uni.paylink.fees.entity.FeePromotion;
import com.uni.paylink.fees.entity.FeeRule;
import com.uni.paylink.fees.repository.FeePromotionRepository;
import com.uni.paylink.fees.repository.FeeRuleRepository;
import com.uni.paylink.fees.strategy.FeeStrategy;
import com.uni.paylink.fees.strategy.PromotionFeeStrategy;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Total fee of a payment (Sprint 1, Member 1). Reads the rule row, picks the strategy and applies
 * an active promotion. The commission is derived from the fee only, never stored twice.
 */
@Service
@Transactional(readOnly = true)
public class FeeService {

    private final FeeRuleRepository rules;
    private final FeePromotionRepository promotions;
    private final FeeStrategyRegistry strategies;
    private final CommissionService commissions;
    private final Clock clock;

    public FeeService(FeeRuleRepository rules, FeePromotionRepository promotions,
            FeeStrategyRegistry strategies, CommissionService commissions, Clock clock) {
        this.rules = rules;
        this.promotions = promotions;
        this.strategies = strategies;
        this.commissions = commissions;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Fee and agent commission for a bill of {@code amount} on {@code serviceCode}. */
    public FeeQuote quote(String serviceCode, Money amount) {
        Objects.requireNonNull(serviceCode, "serviceCode");
        Objects.requireNonNull(amount, "amount");
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("Amount must be positive");
        }
        String code = serviceCode.trim().toUpperCase(Locale.ROOT);
        FeeRule rule = rules.findByServiceCode(code)
                .orElseThrow(() -> new UnknownServiceException(serviceCode));

        FeeStrategy strategy = strategies.forRule(rule);
        List<FeePromotion> active = promotions.findActive(code, Instant.now(clock));
        Money fee = active.isEmpty()
                ? strategy.calculate(rule, amount)
                : new PromotionFeeStrategy(strategy, new Money(active.get(0).getFeeOverride()))
                        .calculate(rule, amount);
        return new FeeQuote(code, amount, fee, commissions.commission(fee));
    }
}
