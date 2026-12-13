package com.uni.paylink.wallet.entity;

import com.uni.paylink.UserType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One wallet per user (V1, {@code wallets}). It has no balance column by design: both balances are
 * the state after the newest ledger entry of this wallet.
 *
 * <p>{@code userType} is denormalised, but a composite foreign key in V1 keeps it identical to
 * {@code users.user_type}, so it can never drift.
 */
@Entity
@Table(name = "wallets")
public class Wallet {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "user_type", nullable = false, columnDefinition = "text")
    private UserType userType;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3, columnDefinition = "char(3)")
    private String currency;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** JPA only. */
    protected Wallet() {
    }

    public static Wallet create(UUID userId, UserType userType) {
        Wallet wallet = new Wallet();
        wallet.id = UUID.randomUUID();
        wallet.userId = userId;
        wallet.userType = userType;
        wallet.currency = "EGP";
        return wallet;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public UserType getUserType() {
        return userType;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
