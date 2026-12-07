package com.uni.paylink.payment.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Payment aggregate. All status changes go through {@link #transitionTo}, which enforces
 * the life cycle and records a PaymentStatusHistory entry in the same step.
 * Pure domain class: no Spring/JPA annotations (add a persistence mapping in the infrastructure layer).
 */
public class Payment {

    private final UUID id;
    private final String reference;        // unique, shown to customer/support, sent to biller (idempotency at biller)
    private final String idempotencyKey;   // unique
    private final UUID customerId;
    private final UUID walletId;
    private final UUID agentId;            // null when paid directly by the customer
    private final UUID billerId;
    private final BigDecimal billAmount;
    private final BigDecimal fee;
    private final BigDecimal totalAmount;  // billAmount + fee: this is what the wallet holds (A-06)
    private final Instant createdAt;

    private PaymentStatus status;
    private String billerReference;
    private String failureReason;
    private Instant updatedAt;
    private long version;                  // optimistic locking
    private final List<PaymentStatusHistory> history = new ArrayList<>();

    private Payment(UUID id, String reference, String idempotencyKey, UUID customerId, UUID walletId,
                    UUID agentId, UUID billerId, BigDecimal billAmount, BigDecimal fee) {
        this.id = id;
        this.reference = reference;
        this.idempotencyKey = idempotencyKey;
        this.customerId = customerId;
        this.walletId = walletId;
        this.agentId = agentId;
        this.billerId = billerId;
        this.billAmount = money(billAmount);
        this.fee = money(fee);
        this.totalAmount = this.billAmount.add(this.fee);
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
        this.status = PaymentStatus.INITIATED;
        this.history.add(new PaymentStatusHistory(UUID.randomUUID(), id, null,
                PaymentStatus.INITIATED, TransitionSource.USER, "Payment initiated", this.createdAt));
    }

    public static Payment initiate(String reference, String idempotencyKey, UUID customerId, UUID walletId,
                                   UUID agentId, UUID billerId, BigDecimal billAmount, BigDecimal fee) {
        Objects.requireNonNull(reference);
        Objects.requireNonNull(idempotencyKey);
        Objects.requireNonNull(customerId);
        Objects.requireNonNull(walletId);
        Objects.requireNonNull(billerId);
        if (billAmount == null || billAmount.signum() <= 0) {
            throw new IllegalArgumentException("billAmount must be > 0");
        }
        if (fee == null || fee.signum() < 0) {
            throw new IllegalArgumentException("fee must be >= 0");
        }
        return new Payment(UUID.randomUUID(), reference, idempotencyKey, customerId, walletId,
                agentId, billerId, billAmount, fee);
    }

    /** Applies a transition if allowed; otherwise throws and changes nothing. */
    public PaymentStatusHistory transitionTo(PaymentStatus target, TransitionSource source, String reason) {
        if (!status.canTransitionTo(target)) {
            throw new IllegalStateTransitionException(status, target);
        }
        PaymentStatusHistory entry = new PaymentStatusHistory(UUID.randomUUID(), id, status, target,
                source, reason, Instant.now());
        this.status = target;
        this.updatedAt = entry.createdAt();
        if (target == PaymentStatus.FAILED || target == PaymentStatus.REJECTED) {
            this.failureReason = reason;
        }
        this.history.add(entry);
        return entry;
    }

    /** Idempotency check: true when a repeated request with the same key has the same content (US-11). */
    public boolean isSameRequestAs(UUID billerId, BigDecimal billAmount) {
        return this.billerId.equals(billerId) && this.billAmount.compareTo(money(billAmount)) == 0;
    }

    public void assertSameRequestAs(UUID billerId, BigDecimal billAmount) {
        if (!isSameRequestAs(billerId, billAmount)) {
            throw new DuplicateRequestConflictException(idempotencyKey);
        }
    }

    public void attachBillerReference(String billerReference) {
        this.billerReference = billerReference;
    }

    private static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    public UUID getId() { return id; }
    public String getReference() { return reference; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public UUID getCustomerId() { return customerId; }
    public UUID getWalletId() { return walletId; }
    public UUID getAgentId() { return agentId; }
    public boolean isAgentPayment() { return agentId != null; }
    public UUID getBillerId() { return billerId; }
    public BigDecimal getBillAmount() { return billAmount; }
    public BigDecimal getFee() { return fee; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public PaymentStatus getStatus() { return status; }
    public String getBillerReference() { return billerReference; }
    public String getFailureReason() { return failureReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }
    public List<PaymentStatusHistory> getHistory() { return Collections.unmodifiableList(history); }
}
