package com.uni.paylink.fees.service;

import com.uni.paylink.Money;
import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Agent commission: a share of the service fee, 40% by default (A-09), configured as
 * {@code paylink.fees.commission-rate} so finance changes it without a deployment of new code.
 */
@Service
public class CommissionService {

    private final BigDecimal rate;

    public CommissionService(@Value("${paylink.fees.commission-rate:0.40}") BigDecimal rate) {
        if (rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Commission rate must be between 0 and 1: " + rate);
        }
        this.rate = rate;
    }

    /** Commission of a fee. A zero fee pays no commission. */
    public Money commission(Money fee) {
        return fee.isPositive() ? fee.multiply(rate) : Money.ZERO;
    }
}
