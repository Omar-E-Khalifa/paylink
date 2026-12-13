package com.uni.paylink.accounts.entity;

import com.uni.paylink.UserType;
import com.uni.paylink.accounts.enums.UserStatus;
import com.uni.paylink.accounts.enums.VerificationLevel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * One identity in {@code users} (V1, widened by V2.1 for {@code password_hash} and AUDITOR).
 *
 * <p>{@code user_type} is immutable after insert: a composite unique key
 * {@code (id, user_type)} is the target of the wallet foreign key, so promoting an account would
 * have to cascade into every referencing row. The brief has no promote/demote operation.
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "user_type", nullable = false, columnDefinition = "text")
    private UserType userType;

    @Column(name = "full_name", nullable = false, columnDefinition = "text")
    private String fullName;

    @Column(columnDefinition = "text")
    private String phone;

    @Column(columnDefinition = "text")
    private String email;

    @Column(name = "password_hash", columnDefinition = "text")
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_level", columnDefinition = "text")
    private VerificationLevel verificationLevel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, columnDefinition = "text")
    private UserStatus status;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** JPA only. */
    protected User() {
    }

    /**
     * A new customer at registration. Starts at BASIC verification (the database requires
     * customers to have a level) and ACTIVE.
     */
    public static User registerCustomer(String fullName, String email, String phone,
            String passwordHash) {
        return create(UserType.CUSTOMER, fullName, email, phone, passwordHash);
    }

    /**
     * A new identity of any type. Only customers carry a verification level, so the level stays
     * null for staff and agents (V1 CHECK: a level outside CUSTOMER would be a data bug).
     */
    public static User create(UserType userType, String fullName, String email, String phone,
            String passwordHash) {
        User user = new User();
        user.id = UUID.randomUUID();
        user.userType = userType;
        user.fullName = fullName;
        user.email = email;
        user.phone = phone;
        user.passwordHash = passwordHash;
        user.verificationLevel = userType == UserType.CUSTOMER ? VerificationLevel.BASIC : null;
        user.status = UserStatus.ACTIVE;
        return user;
    }

    /** US: upgrade after the documents were checked. BASIC is the registration default. */
    public void upgradeToVerified() {
        this.verificationLevel = VerificationLevel.VERIFIED;
    }

    public UUID getId() {
        return id;
    }

    public UserType getUserType() {
        return userType;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPhone() {
        return phone;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public VerificationLevel getVerificationLevel() {
        return verificationLevel;
    }

    public UserStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
