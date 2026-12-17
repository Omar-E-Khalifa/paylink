package com.uni.paylink.payment.repository;

import com.uni.paylink.Money;
import com.uni.paylink.payment.entity.Payment;
import com.uni.paylink.payment.entity.PaymentJpaEntity;
import com.uni.paylink.payment.entity.PaymentStatus;
import com.uni.paylink.payment.entity.PaymentStatusHistory;
import com.uni.paylink.payment.entity.PaymentStatusHistoryJpaEntity;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Repository;

/**
 * {@link PaymentRepository} on JPA. A save writes the payment row, then inserts only the history
 * entries that are not stored yet, so the append-only table is never updated.
 *
 * <p>Concurrency: the row carries an optimistic {@code version}. Saving a payment that was read
 * at an older version than the stored row fails with {@link OptimisticLockingFailureException},
 * so a duplicate callback and a re-query can never both move the same payment.
 */
@Repository
public class JpaPaymentRepository implements PaymentRepository {

    private static final List<PaymentStatus> DAILY_LIMIT_STATUSES = Arrays.stream(PaymentStatus.values())
            .filter(PaymentStatus::countsTowardDailyLimit)
            .toList();

    private final PaymentRowRepository rows;
    private final PaymentHistoryRowRepository historyRows;

    public JpaPaymentRepository(PaymentRowRepository rows, PaymentHistoryRowRepository historyRows) {
        this.rows = rows;
        this.historyRows = historyRows;
    }

    @Override
    public Payment save(Payment payment) {
        PaymentJpaEntity row = rows.findById(payment.getId())
                .map(stored -> {
                    if (stored.getVersion() != payment.getVersion()) {
                        throw new OptimisticLockingFailureException("Payment " + payment.getReference()
                                + " changed since it was read (version " + payment.getVersion()
                                + ", stored " + stored.getVersion() + ")");
                    }
                    stored.copyStateFrom(payment);
                    return stored;
                })
                .orElseGet(() -> PaymentJpaEntity.newRow(payment));
        PaymentJpaEntity saved = rows.saveAndFlush(row);

        Set<UUID> storedEntries = new HashSet<>();
        for (PaymentStatusHistoryJpaEntity entry : historyRows.findByPaymentIdOrderByCreatedAtAsc(payment.getId())) {
            storedEntries.add(entry.getId());
        }
        List<PaymentStatusHistoryJpaEntity> fresh = payment.getHistory().stream()
                .filter(entry -> !storedEntries.contains(entry.id()))
                .map(PaymentStatusHistoryJpaEntity::of)
                .toList();
        historyRows.saveAllAndFlush(fresh);
        return withHistory(saved);
    }

    @Override
    public Optional<Payment> findById(UUID id) {
        return rows.findById(id).map(this::withHistory);
    }

    @Override
    public Optional<Payment> findByReference(String reference) {
        return rows.findByReference(reference).map(this::withHistory);
    }

    @Override
    public Optional<Payment> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey) {
        return rows.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey).map(this::withHistory);
    }

    @Override
    public List<Payment> findByStatusAndNextRetryAtBefore(PaymentStatus status, Instant now) {
        return rows.findByStatusAndNextRetryAtBefore(status, now).stream().map(this::withHistory).toList();
    }

    @Override
    public List<Payment> findByStatus(PaymentStatus status) {
        return rows.findByStatus(status).stream().map(this::withHistory).toList();
    }

    @Override
    public List<Payment> findByStatusAndSentAtBefore(PaymentStatus status, Instant before) {
        return rows.findByStatusAndSentAtBefore(status, before).stream().map(this::withHistory).toList();
    }

    @Override
    public Money sumDailyLimitTotalsSince(UUID customerId, Instant since) {
        BigDecimal sum = rows.sumTotalsSince(customerId, since, DAILY_LIMIT_STATUSES);
        return sum == null ? Money.ZERO : new Money(sum);
    }

    @Override
    public long countCreatedSince(UUID customerId, Instant since) {
        return rows.countByCustomerIdAndCreatedAtGreaterThanEqual(customerId, since);
    }

    private Payment withHistory(PaymentJpaEntity row) {
        List<PaymentStatusHistory> stored = historyRows.findByPaymentIdOrderByCreatedAtAsc(row.getId())
                .stream().map(PaymentStatusHistoryJpaEntity::toEntry).toList();
        return row.toPayment(inTransitionOrder(stored));
    }

    /**
     * Several steps of one request can share a microsecond, so the timestamp alone may not order
     * them. Each entry starts where the previous one ended, and a status is never entered twice,
     * so following that chain from the first entry gives the true order.
     */
    static List<PaymentStatusHistory> inTransitionOrder(List<PaymentStatusHistory> byTime) {
        List<PaymentStatusHistory> remaining = new ArrayList<>(byTime);
        List<PaymentStatusHistory> ordered = new ArrayList<>(byTime.size());
        PaymentStatus current = null;
        while (!remaining.isEmpty()) {
            PaymentStatus from = current;
            Optional<PaymentStatusHistory> next = remaining.stream()
                    .filter(entry -> entry.fromStatus() == from)
                    .findFirst();
            if (next.isEmpty()) {
                ordered.addAll(remaining);
                break;
            }
            ordered.add(next.get());
            remaining.remove(next.get());
            current = next.get().toStatus();
        }
        return ordered;
    }
}
