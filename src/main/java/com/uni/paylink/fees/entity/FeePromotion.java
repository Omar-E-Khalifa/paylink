package com.uni.paylink.fees.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A window in which a service is priced at {@code feeOverride} instead of its rule
 * (the brief's "0 during the promotion").
 *
 * <p>An empty table is normal: operations add a row for the length of a campaign.
 */
@Entity
@Table(name = "fee_promotions")
public class FeePromotion {

    @Id
    private UUID id;

    @Column(name = "service_code", nullable = false, columnDefinition = "text")
    private String serviceCode;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Column(name = "fee_override", nullable = false, precision = 19, scale = 2)
    private BigDecimal feeOverride;

    /** JPA only. */
    protected FeePromotion() {
    }

    /** A campaign window for one service, used by operations and by the tests. */
    public static FeePromotion campaign(String serviceCode, Instant startsAt, Instant endsAt,
            BigDecimal feeOverride) {
        if (!endsAt.isAfter(startsAt)) {
            throw new IllegalArgumentException("A promotion must end after it starts");
        }
        FeePromotion promotion = new FeePromotion();
        promotion.id = UUID.randomUUID();
        promotion.serviceCode = serviceCode;
        promotion.startsAt = startsAt;
        promotion.endsAt = endsAt;
        promotion.feeOverride = feeOverride;
        return promotion;
    }

    public boolean isActiveAt(Instant moment) {
        return !moment.isBefore(startsAt) && moment.isBefore(endsAt);
    }

    public UUID getId() {
        return id;
    }

    public String getServiceCode() {
        return serviceCode;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public BigDecimal getFeeOverride() {
        return feeOverride;
    }
}
