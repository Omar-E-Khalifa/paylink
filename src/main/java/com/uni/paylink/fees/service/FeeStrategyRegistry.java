package com.uni.paylink.fees.service;

import com.uni.paylink.fees.entity.FeeRule;
import com.uni.paylink.fees.entity.FeeStrategyType;
import com.uni.paylink.fees.strategy.FeeStrategy;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Picks the strategy of a rule row. All three strategies are Spring beans, so adding one is enough. */
@Component
public class FeeStrategyRegistry {

    private final Map<FeeStrategyType, FeeStrategy> byType;

    public FeeStrategyRegistry(List<FeeStrategy> strategies) {
        this.byType = strategies.stream()
                .collect(Collectors.toUnmodifiableMap(FeeStrategy::type, Function.identity()));
    }

    public FeeStrategy forRule(FeeRule rule) {
        FeeStrategy strategy = byType.get(rule.getStrategy());
        if (strategy == null) {
            throw new IllegalStateException("No fee strategy registered for " + rule.getStrategy());
        }
        return strategy;
    }
}
