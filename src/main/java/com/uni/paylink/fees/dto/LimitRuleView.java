package com.uni.paylink.fees.dto;

import com.uni.paylink.Money;
import com.uni.paylink.fees.entity.LimitRule;

/** Current daily limit of one verification level, as the admin screen shows it. */
public record LimitRuleView(String verificationLevel, Money dailyLimit) {

    public static LimitRuleView of(LimitRule rule) {
        return new LimitRuleView(rule.getVerificationLevel(),
                new Money(rule.getDailyLimit()));
    }
}
