package com.uni.paylink.wallet.dto;

import com.uni.paylink.Money;
import java.util.Objects;
import java.util.UUID;

/**
 * Fee settlement that a confirmed payment books together with its capture (rule L8).
 * The Fees module calculates both amounts from configuration; the wallet only records them
 * and checks that they are consistent, so the 40% commission is never hard-coded here.
 *
 * @param fee service fee charged to the customer, never negative (0 during a promotion)
 * @param agentCommission part of the fee paid to the agent, never negative and never above the fee
 * @param agentId owner of the agent wallet; required when agentCommission is positive, else null
 */
public record CaptureSettlement(Money fee, Money agentCommission, UUID agentId) {

    public CaptureSettlement {
        Objects.requireNonNull(fee, "fee");
        Objects.requireNonNull(agentCommission, "agentCommission");
        if (fee.isNegative() || agentCommission.isNegative()) {
            throw new IllegalArgumentException("fee and agentCommission must not be negative");
        }
        if (agentCommission.isGreaterThan(fee)) {
            throw new IllegalArgumentException("agentCommission must not exceed the fee");
        }
        if (agentCommission.isPositive() && agentId == null) {
            throw new IllegalArgumentException("agentId is required when a commission is paid");
        }
    }
}
