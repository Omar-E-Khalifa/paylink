package com.uni.paylink.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One row of {@code billers} (V2_7). Billers are never deleted: disabling hides one from
 * customers while old payments to its services stay readable (US-06, US-08).
 */
@Entity
@Table(name = "billers")
public class Biller {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, columnDefinition = "text")
    private String code;

    @Column(nullable = false, columnDefinition = "text")
    private String name;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** JPA only. */
    protected Biller() {
    }

    public static Biller create(String code, String name, Instant createdAt) {
        Biller biller = new Biller();
        biller.id = UUID.randomUUID();
        biller.code = Objects.requireNonNull(code, "code");
        biller.name = Objects.requireNonNull(name, "name");
        biller.active = true;
        biller.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        return biller;
    }

    public void rename(String name) {
        this.name = Objects.requireNonNull(name, "name");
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

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
