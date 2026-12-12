package com.uni.paylink.fees.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * One row of {@code fee_rules}: how a service is priced. The strategy type plus its parameters is
 * the whole rule, so a new service is a row, not a code change.
 *
 * <p>The numeric columns are nullable because each strategy uses a different subset; the database
 * CHECK in V2.4 keeps the shape consistent.
 */
@Entity
@Table(name = "fee_rules")
public class FeeRule {

    @Id
    private UUID id;

    @Column(name = "service_code", nullable = false, unique = true, columnDefinition = "text")
    private String serviceCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, columnDefinition = "text")
    private FeeStrategyType strategy;

    @Column(name = "fixed_amount", precision = 19, scale = 2)
    private BigDecimal fixedAmount;

    @Column(precision = 9, scale = 4)
    private BigDecimal percentage;

    @Column(name = "min_fee", precision = 19, scale = 2)
    private BigDecimal minFee;

    @Column(name = "threshold_amount", precision = 19, scale = 2)
    private BigDecimal thresholdAmount;

    @Column(name = "at_or_below_fee", precision = 19, scale = 2)
    private BigDecimal atOrBelowFee;

    @Column(name = "above_fee", precision = 19, scale = 2)
    private BigDecimal aboveFee;

    /** JPA only. */
    protected FeeRule() {
    }

    /** A new rule, used by the admin service (US-21). The shape is checked before this call. */
    public static FeeRule create(String serviceCode, FeeStrategyType strategy,
            BigDecimal fixedAmount, BigDecimal percentage, BigDecimal minFee,
            BigDecimal thresholdAmount, BigDecimal atOrBelowFee, BigDecimal aboveFee) {
        FeeRule rule = new FeeRule();
        rule.id = UUID.randomUUID();
        rule.serviceCode = serviceCode;
        rule.update(strategy, fixedAmount, percentage, minFee, thresholdAmount, atOrBelowFee,
                aboveFee);
        return rule;
    }

    /**
     * Replaces every parameter, so the unused ones of the previous strategy are cleared as well.
     * Only the admin service calls this; the database CHECK is the last guard against a mixed row.
     */
    public void update(FeeStrategyType strategy, BigDecimal fixedAmount, BigDecimal percentage,
            BigDecimal minFee, BigDecimal thresholdAmount, BigDecimal atOrBelowFee,
            BigDecimal aboveFee) {
        this.strategy = strategy;
        this.fixedAmount = fixedAmount;
        this.percentage = percentage;
        this.minFee = minFee;
        this.thresholdAmount = thresholdAmount;
        this.atOrBelowFee = atOrBelowFee;
        this.aboveFee = aboveFee;
    }

    public static FeeRule fixed(String serviceCode, BigDecimal amount) {
        FeeRule rule = new FeeRule();
        rule.id = UUID.randomUUID();
        rule.serviceCode = serviceCode;
        rule.strategy = FeeStrategyType.FIXED;
        rule.fixedAmount = amount;
        return rule;
    }

    public static FeeRule percentage(String serviceCode, BigDecimal percentage, BigDecimal minFee) {
        FeeRule rule = new FeeRule();
        rule.id = UUID.randomUUID();
        rule.serviceCode = serviceCode;
        rule.strategy = FeeStrategyType.PERCENTAGE;
        rule.percentage = percentage;
        rule.minFee = minFee;
        return rule;
    }

    public static FeeRule tiered(String serviceCode, BigDecimal threshold, BigDecimal atOrBelow,
            BigDecimal above) {
        FeeRule rule = new FeeRule();
        rule.id = UUID.randomUUID();
        rule.serviceCode = serviceCode;
        rule.strategy = FeeStrategyType.TIERED;
        rule.thresholdAmount = threshold;
        rule.atOrBelowFee = atOrBelow;
        rule.aboveFee = above;
        return rule;
    }

    public UUID getId() {
        return id;
    }

    public String getServiceCode() {
        return serviceCode;
    }

    public FeeStrategyType getStrategy() {
        return strategy;
    }

    public BigDecimal getFixedAmount() {
        return fixedAmount;
    }

    public BigDecimal getPercentage() {
        return percentage;
    }

    public BigDecimal getMinFee() {
        return minFee;
    }

    public BigDecimal getThresholdAmount() {
        return thresholdAmount;
    }

    public BigDecimal getAtOrBelowFee() {
        return atOrBelowFee;
    }

    public BigDecimal getAboveFee() {
        return aboveFee;
    }
}
