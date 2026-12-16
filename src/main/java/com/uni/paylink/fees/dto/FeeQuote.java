package com.uni.paylink.fees.dto;

import com.uni.paylink.Money;

/**
 * What a service costs for a given bill, including the agent commission that will be booked on
 * capture (Payment Processing passes both to {@code WalletService.capture}).
 */
public record FeeQuote(
        String serviceCode,
        Money amount,
        Money fee,
        Money agentCommission) {
}
