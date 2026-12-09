package com.uni.paylink.payment.entity;

import com.uni.paylink.Money;
import com.uni.paylink.integration.dto.FailureReason;
import com.uni.paylink.payment.exception.DuplicateRequestConflictException;
import com.uni.paylink.payment.exception.IllegalStateTransitionException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Payment aggregate. All status changes go through {@link #transitionTo} or {@link #fail},
 * which enforce the life cycle and record a PaymentStatusHistory entry in the same step.
 * Pure domain class: no Spring/JPA annotations (add a persistence mapping in the
 * infrastructure layer).
 */
public class Payment {

    private final UUID id;
    private final String reference;
    private final String idempotencyKey;
    private final UUID customerId;
    private final UUID walletId;
    private final UUID agentId;
    private final UUID billerId;
    private final UUID serviceId;
    private final String accountIdentifier;
    private final Money billAmount;
    private final Money fee;
    private final Money totalAmount;
    private final Instant createdAt;

    private PaymentStatus status;
    private String billerReference;
    private String failureCode;
    private String failureMessage;
    private Instant sentAt;
    private Instant completedAt;
    private Instant nextRetryAt;
    private int retryCount;
    private Instant updatedAt;
    private long version;
    private final List<PaymentStatusHistory> history = new ArrayList<>();

    private Payment(UUID id, String reference, String idempotencyKey, UUID customerId,
                    UUID walletId, UUID agentId, UUID billerId, UUID serviceId,
                    String accountIdentifier, Money billAmount, Money fee) {
        this.id = id;
        this.reference = reference;
        this.idempotencyKey = idempotencyKey;
        this.customerId = customerId;
        this.walletId = walletId;
        this.agentId = agentId;
        this.billerId = billerId;
        this.serviceId = serviceId;
        this.accountIdentifier = accountIdentifier;
        this.billAmount = billAmount;
        this.fee = fee;
        this.totalAmount = billAmount.add(fee);
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
        this.status = PaymentStatus.INITIATED;
        this.history.add(new PaymentStatusHistory(UUID.randomUUID(), id, null,
                PaymentStatus.INITIATED, TransitionSource.USER, "Payment initiated",
                this.createdAt));
    }

    public static Payment initiate(String reference, String idempotencyKey, UUID customerId,
                                   UUID walletId, UUID agentId, UUID billerId, UUID serviceId,
                                   String accountIdentifier, Money billAmount, Money fee) {
        Objects.requireNonNull(reference);
        Objects.requireNonNull(idempotencyKey);
        Objects.requireNonNull(customerId);
        Objects.requireNonNull(walletId);
        Objects.requireNonNull(billerId);
        Objects.requireNonNull(serviceId);
        if (accountIdentifier == null || accountIdentifier.isBlank()) {
            throw new IllegalArgumentException("accountIdentifier must not be blank");
        }
        Objects.requireNonNull(billAmount);
        Objects.requireNonNull(fee);
        if (billAmount.amount().signum() <= 0) {
            throw new IllegalArgumentException("billAmount must be > 0");
        }
        if (fee.amount().signum() < 0) {
            throw new IllegalArgumentException("fee must be >= 0");
        }
        return new Payment(UUID.randomUUID(), reference, idempotencyKey, customerId, walletId,
                agentId, billerId, serviceId, accountIdentifier, billAmount, fee);
    }

    /**
     * Applies a transition if allowed; otherwise throws and changes nothing.
     * FAILED and REJECTED must use {@link #fail} so a stable failure code is always recorded.
     */
    public PaymentStatusHistory transitionTo(PaymentStatus target, TransitionSource source,
                                             String reason) {
        if (target == PaymentStatus.FAILED || target == PaymentStatus.REJECTED) {
            throw new IllegalArgumentException("Use fail(...) to move to " + target);
        }
        return apply(target, source, reason);
    }

    /** Moves to FAILED or REJECTED and records a stable code plus a customer-facing message. */
    public PaymentStatusHistory fail(PaymentStatus target, TransitionSource source,
                                     String code, String message) {
        if (target != PaymentStatus.FAILED && target != PaymentStatus.REJECTED) {
            throw new IllegalArgumentException("fail(...) only moves to FAILED or REJECTED");
        }
        Objects.requireNonNull(code);
        PaymentStatusHistory entry = apply(target, source, message);
        this.failureCode = code;
        this.failureMessage = message;
        return entry;
    }

    /** Convenience for biller refusals: the code is the FailureReason name. */
    public PaymentStatusHistory fail(PaymentStatus target, TransitionSource source,
                                     FailureReason reason) {
        return fail(target, source, reason.name(), reason.message());
    }

    private PaymentStatusHistory apply(PaymentStatus target, TransitionSource source,
                                       String reason) {
        if (!status.canTransitionTo(target)) {
            throw new IllegalStateTransitionException(status, target);
        }
        PaymentStatusHistory entry = new PaymentStatusHistory(UUID.randomUUID(), id, status,
                target, source, reason, Instant.now());
        this.status = target;
        this.updatedAt = entry.createdAt();
        if (target == PaymentStatus.SENT_TO_BILLER) {
            this.sentAt = entry.createdAt();
        }
        if (target == PaymentStatus.COMPLETED) {
            this.completedAt = entry.createdAt();
        }
        if (target != PaymentStatus.UNKNOWN) {
            this.nextRetryAt = null;
        }
        this.history.add(entry);
        return entry;
    }

    /** Sets when the Unknown re-query is due (1, 5 and 15 minutes). Only valid in UNKNOWN. */
    public void scheduleRetry(Instant nextRetryAt) {
        requireUnknown();
        this.nextRetryAt = nextRetryAt;
    }

    /** Counts one re-query attempt. Only valid in UNKNOWN. */
    public void registerRetryAttempt() {
        requireUnknown();
        this.retryCount++;
        this.updatedAt = Instant.now();
    }

    private void requireUnknown() {
        if (status != PaymentStatus.UNKNOWN) {
            throw new IllegalStateException("Retries only apply to UNKNOWN payments");
        }
    }

    /**
     * Idempotency check (US-11): a repeated request with the same key is the same request only
     * if biller, service, account identifier (e.g. meter number) and amount all match.
     */
    public boolean isSameRequestAs(UUID billerId, UUID serviceId, String accountIdentifier,
                                   Money billAmount) {
        return this.billerId.equals(billerId)
                && this.serviceId.equals(serviceId)
                && this.accountIdentifier.equals(accountIdentifier)
                && this.billAmount.equals(billAmount);
    }

    public void assertSameRequestAs(UUID billerId, UUID serviceId, String accountIdentifier,
                                    Money billAmount) {
        if (!isSameRequestAs(billerId, serviceId, accountIdentifier, billAmount)) {
            throw new DuplicateRequestConflictException(idempotencyKey);
        }
    }

    public void attachBillerReference(String billerReference) {
        this.billerReference = billerReference;
    }

    public UUID getId() { return id; }
    public String getReference() { return reference; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public UUID getCustomerId() { return customerId; }
    public UUID getWalletId() { return walletId; }
    public UUID getAgentId() { return agentId; }
    public boolean isAgentPayment() { return agentId != null; }
    public UUID getBillerId() { return billerId; }
    public UUID getServiceId() { return serviceId; }
    public String getAccountIdentifier() { return accountIdentifier; }
    public Money getBillAmount() { return billAmount; }
    public Money getFee() { return fee; }
    public Money getTotalAmount() { return totalAmount; }
    public PaymentStatus getStatus() { return status; }
    public String getBillerReference() { return billerReference; }
    public String getFailureCode() { return failureCode; }
    public String getFailureMessage() { return failureMessage; }
    public Instant getSentAt() { return sentAt; }
    public Instant getCompletedAt() { return completedAt; }
    public Instant getNextRetryAt() { return nextRetryAt; }
    public int getRetryCount() { return retryCount; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }
    public List<PaymentStatusHistory> getHistory() {
        return Collections.unmodifiableList(history);
    }
}
