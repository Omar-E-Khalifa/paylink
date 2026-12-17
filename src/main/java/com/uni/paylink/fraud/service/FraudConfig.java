package com.uni.paylink.fraud.service;

import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.fees.service.LimitService;
import com.uni.paylink.fraud.repository.AccountBlockRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the fraud chain in the order that matters: an already blocked account stops first, a
 * rapid-fire attempt records its ten-minute block next, and the daily limit is checked last
 * against fees configuration. Each rule is otherwise independent.
 */
@Configuration(proxyBeanMethods = false)
class FraudConfig {

    @Bean
    FraudChain fraudChain(AccountBlockRepository blocks, AccountService accounts,
            LimitService limits) {
        BlockedAccountRule blocked = new BlockedAccountRule(blocks);
        VelocityRule velocity = new VelocityRule(blocks);
        DailyLimitRule daily = new DailyLimitRule(accounts, limits);
        blocked.linkWith(velocity).linkWith(daily);
        return new FraudChain(blocked);
    }
}
