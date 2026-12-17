package com.uni.paylink.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One row of {@code biller_services} (V2_7): a payable service of a biller with its amount range.
 * The code is what fee rules are keyed by, so it is immutable after creation (US-08).
 */
@Entity
@Table(name = "biller_services")
public class BillerService {

    @Id
    private UUID id;

    @Column(name = "biller_id", nullable = false, updatable = false)
    private UUID billerId;

    @Column(nullable = false, columnDefinition = "text")
    private String code;

    @Column(nullable = false, columnDefinition = "text")
    private String name;

    @Column(name = "min_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal minAmount;

    @Column(name = "max_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal maxAmount;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** JPA only. */
    protected BillerService() {
    }

    public static BillerService create(UUID billerId, String code, String name,
            BigDecimal minAmount, BigDecimal maxAmount, Instant createdAt) {
        BillerService service = new BillerService();
        service.id = UUID.randomUUID();
        service.billerId = Objects.requireNonNull(billerId, "billerId");
        service.code = Objects.requireNonNull(code, "code");
        service.name = Objects.requireNonNull(name, "name");
        service.minAmount = Objects.requireNonNull(minAmount, "minAmount");
        service.maxAmount = Objects.requireNonNull(maxAmount, "maxAmount");
        service.active = true;
        service.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        return service;
    }

    public void update(String name, BigDecimal minAmount, BigDecimal maxAmount) {
        this.name = Objects.requireNonNull(name, "name");
        this.minAmount = Objects.requireNonNull(minAmount, "minAmount");
        this.maxAmount = Objects.requireNonNull(maxAmount, "maxAmount");
    }

    public void disable() {
        this.active = false;
    }

    public void enable() {
        this.active = true;
    }

    public UUID getId() {
        return id;
    }

    public UUID getBillerId() {
        return billerId;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getMinAmount() {
        return minAmount;
    }

    public BigDecimal getMaxAmount() {
        return maxAmount;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
