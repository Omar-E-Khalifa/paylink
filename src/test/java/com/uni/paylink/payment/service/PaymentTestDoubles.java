package com.uni.paylink.payment.service;

import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.catalog.dto.BillerServiceView;
import com.uni.paylink.catalog.service.BillerCatalog;
import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.BillerPaymentRequest;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.InquiryRequest;
import com.uni.paylink.integration.dto.InquiryResult;
import com.uni.paylink.integration.service.BillerAdapter;
import com.uni.paylink.payment.entity.Payment;
import com.uni.paylink.payment.entity.PaymentSnapshot;
import com.uni.paylink.payment.entity.PaymentStatus;
import com.uni.paylink.payment.repository.PaymentRepository;
import com.uni.paylink.wallet.dto.CaptureSettlement;
import com.uni.paylink.wallet.dto.LedgerEntryView;
import com.uni.paylink.wallet.dto.WalletBalance;
import com.uni.paylink.wallet.service.InsufficientFundsException;
import com.uni.paylink.wallet.service.WalletService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

/** Hand-written doubles: they keep real balances and real constraints, so the tests check money, not calls. */
final class PaymentTestDoubles {

    private PaymentTestDoubles() {
    }

    /** The two unique rules of V2_7 that the service relies on, enforced in memory. */
    static final class InMemoryPayments implements PaymentRepository {

        private static final Set<PaymentStatus> IN_FLIGHT = EnumSet.of(PaymentStatus.INITIATED,
                PaymentStatus.FUNDS_HELD, PaymentStatus.SENT_TO_BILLER, PaymentStatus.UNKNOWN);

        final Map<UUID, Payment> rows = new LinkedHashMap<>();

        @Override
        public Payment save(Payment payment) {
            Payment stored = rows.get(payment.getId());
            if (stored != null && stored.getVersion() != payment.getVersion()) {
                throw new OptimisticLockingFailureException("payment changed since it was read");
            }
            for (Payment other : rows.values()) {
                if (other.getId().equals(payment.getId())) {
                    continue;
                }
                if (other.getCustomerId().equals(payment.getCustomerId())
                        && other.getIdempotencyKey().equals(payment.getIdempotencyKey())) {
                    throw new DataIntegrityViolationException("ux_payments_customer_idempotency");
                }
                if (IN_FLIGHT.contains(other.getStatus()) && IN_FLIGHT.contains(payment.getStatus())
                        && other.getServiceId().equals(payment.getServiceId())
                        && other.getAccountIdentifier().equals(payment.getAccountIdentifier())) {
                    throw new DataIntegrityViolationException("ux_payments_one_inflight_bill");
                }
            }
            Payment saved = copy(payment, stored == null ? 0L : stored.getVersion() + 1);
            rows.put(saved.getId(), saved);
            return copy(saved, saved.getVersion());
        }

        /** Like a database: callers get their own copy, and only save() changes what is stored. */
        private static Payment copy(Payment p, long version) {
            return Payment.restore(new PaymentSnapshot(p.getId(), p.getReference(), p.getIdempotencyKey(),
                    p.getCustomerId(), p.getWalletId(), p.getAgentId(), p.getBillerId(), p.getServiceId(),
                    p.getAccountIdentifier(), p.getBillAmount(), p.getFee(), p.getStatus(),
                    p.getBillerReference(), p.getFailureCode(), p.getFailureMessage(), p.getSentAt(),
                    p.getCompletedAt(), p.getNextRetryAt(), p.getRetryCount(), p.getCreatedAt(),
                    p.getUpdatedAt(), version), new ArrayList<>(p.getHistory()));
        }

        private Optional<Payment> copyOf(Optional<Payment> stored) {
            return stored.map(p -> copy(p, p.getVersion()));
        }

        /** Transactions over this store: a failed callback leaves the rows as they were. */
        TransactionOperations transactions() {
            return new TransactionOperations() {
                @Override
                public <T> T execute(TransactionCallback<T> action) {
                    Map<UUID, Payment> before = new LinkedHashMap<>(rows);
                    try {
                        return action.doInTransaction(null);
                    } catch (RuntimeException | Error rollback) {
                        rows.clear();
                        rows.putAll(before);
                        throw rollback;
                    }
                }
            };
        }

        @Override
        public Optional<Payment> findById(UUID id) {
            return copyOf(Optional.ofNullable(rows.get(id)));
        }

        @Override
        public Optional<Payment> findByReference(String reference) {
            return copyOf(rows.values().stream().filter(p -> p.getReference().equals(reference)).findFirst());
        }

        @Override
        public Optional<Payment> findByCustomerIdAndIdempotencyKey(UUID customerId, String key) {
            return copyOf(rows.values().stream()
                    .filter(p -> p.getCustomerId().equals(customerId) && p.getIdempotencyKey().equals(key))
                    .findFirst());
        }

        @Override
        public List<Payment> findByStatusAndNextRetryAtBefore(PaymentStatus status, Instant now) {
            return rows.values().stream()
                    .filter(p -> p.getStatus() == status && p.getNextRetryAt() != null
                            && p.getNextRetryAt().isBefore(now))
                    .map(p -> copy(p, p.getVersion()))
                    .toList();
        }

        @Override
        public List<Payment> findByStatus(PaymentStatus status) {
            return rows.values().stream()
                    .filter(p -> p.getStatus() == status)
                    .map(p -> copy(p, p.getVersion()))
                    .toList();
        }

        @Override
        public List<Payment> findByStatusAndSentAtBefore(PaymentStatus status, Instant before) {
            return rows.values().stream()
                    .filter(p -> p.getStatus() == status && p.getSentAt() != null
                            && p.getSentAt().isBefore(before))
                    .map(p -> copy(p, p.getVersion()))
                    .toList();
        }

        @Override
        public Money sumDailyLimitTotalsSince(UUID customerId, Instant since) {
            return rows.values().stream()
                    .filter(p -> p.getCustomerId().equals(customerId) && !p.getCreatedAt().isBefore(since)
                            && p.getStatus().countsTowardDailyLimit())
                    .map(Payment::getTotalAmount)
                    .reduce(Money.ZERO, Money::add);
        }

        @Override
        public long countCreatedSince(UUID customerId, Instant since) {
            return rows.values().stream()
                    .filter(p -> p.getCustomerId().equals(customerId) && !p.getCreatedAt().isBefore(since))
                    .count();
        }
    }

    /** A wallet with real available/held balances; insufficient funds behave like the real one. */
    static final class FakeWallet implements WalletService {

        final Map<UUID, UUID> walletOfUser = new HashMap<>();
        final Map<UUID, Money> available = new HashMap<>();
        final Map<UUID, Money> held = new HashMap<>();
        final Map<UUID, UUID> holdWallet = new HashMap<>();
        final Map<UUID, Money> holdAmount = new HashMap<>();
        final Map<UUID, CaptureSettlement> captures = new HashMap<>();
        final List<UUID> releases = new ArrayList<>();
        final List<UUID> holds = new ArrayList<>();
        /** Payments whose capture fails, to prove one broken payment does not stop the others. */
        final Set<UUID> failingCaptures = new HashSet<>();
        /** Order of wallet calls and biller calls, to prove the hold comes first (US-10). */
        final List<String> journal;

        FakeWallet(List<String> journal) {
            this.journal = journal;
        }

        UUID open(UUID userId, String balance) {
            UUID walletId = UUID.randomUUID();
            walletOfUser.put(userId, walletId);
            available.put(walletId, new Money(new BigDecimal(balance)));
            held.put(walletId, Money.ZERO);
            return walletId;
        }

        @Override
        public UUID createWallet(UUID userId, UserType userType) {
            return open(userId, "0.00");
        }

        @Override
        public UUID getWalletId(UUID userId) {
            return walletOfUser.get(userId);
        }

        @Override
        public void topUp(UUID walletId, Money amount, String reference, String reason, UUID actorId) {
            available.merge(walletId, amount, Money::add);
        }

        @Override
        public void topUpAsAgent(UUID customerUserId, Money amount, String reference, String reason,
                UUID agentId) {
            topUp(getWalletId(customerUserId), amount, reference, reason, agentId);
        }

        @Override
        public void hold(UUID walletId, UUID paymentId, Money amount, UUID actorId) {
            if (holdWallet.containsKey(paymentId)) {
                return;
            }
            if (amount.isGreaterThan(available.get(walletId))) {
                throw new InsufficientFundsException(walletId);
            }
            journal.add("hold " + amount.amount());
            holds.add(paymentId);
            available.put(walletId, available.get(walletId).subtract(amount));
            held.put(walletId, held.get(walletId).add(amount));
            holdWallet.put(paymentId, walletId);
            holdAmount.put(paymentId, amount);
        }

        @Override
        public void capture(UUID paymentId, CaptureSettlement settlement, UUID actorId) {
            if (failingCaptures.contains(paymentId)) {
                throw new IllegalStateException("capture failed for " + paymentId);
            }
            if (captures.containsKey(paymentId)) {
                return;
            }
            journal.add("capture");
            UUID walletId = holdWallet.get(paymentId);
            held.put(walletId, held.get(walletId).subtract(holdAmount.get(paymentId)));
            captures.put(paymentId, settlement);
        }

        @Override
        public void release(UUID paymentId, UUID actorId) {
            if (releases.contains(paymentId)) {
                return;
            }
            journal.add("release");
            UUID walletId = holdWallet.get(paymentId);
            held.put(walletId, held.get(walletId).subtract(holdAmount.get(paymentId)));
            available.put(walletId, available.get(walletId).add(holdAmount.get(paymentId)));
            releases.add(paymentId);
        }

        @Override
        public WalletBalance getBalance(UUID walletId) {
            return new WalletBalance(available.get(walletId), held.get(walletId));
        }

        @Override
        public Money getAvailableBalance(UUID walletId) {
            return available.get(walletId);
        }

        @Override
        public List<LedgerEntryView> getTransactionHistory(UUID walletId) {
            List<LedgerEntryView> entries = new ArrayList<>();
            holdWallet.forEach((paymentId, wallet) -> {
                if (wallet.equals(walletId)) {
                    entries.add(new LedgerEntryView(1L, "HOLD", holdAmount.get(paymentId), "hold",
                            paymentId, Instant.now(), LedgerEntryView.POSTED));
                }
            });
            entries.add(new LedgerEntryView(2L, "TOP_UP", Money.ZERO, "someone else's", null,
                    Instant.now(), LedgerEntryView.POSTED));
            return entries;
        }
    }

    /** One biller whose answers the test scripts in advance. */
    static final class ScriptedBiller implements BillerAdapter {

        private final BillerCode code;
        private final List<String> journal;
        InquiryResult inquiry;
        final Deque<BillerResult> payResults = new ConcurrentLinkedDeque<>();
        BillerResult statusResult = BillerResult.pending(null);
        RuntimeException statusFailure;
        RuntimeException payFailure;
        /** How long pay() takes before answering, to play a biller that hangs. */
        volatile long payDelayMs;
        final AtomicInteger payCalls = new AtomicInteger();
        final AtomicInteger statusCalls = new AtomicInteger();
        BillerPaymentRequest lastPayment;

        ScriptedBiller(BillerCode code, List<String> journal) {
            this.code = code;
            this.journal = journal;
        }

        @Override
        public BillerCode code() {
            return code;
        }

        @Override
        public InquiryResult inquire(InquiryRequest request) {
            return inquiry;
        }

        @Override
        public BillerResult pay(BillerPaymentRequest request) {
            if (payDelayMs > 0) {
                try {
                    Thread.sleep(payDelayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            journal.add("pay " + code);
            payCalls.incrementAndGet();
            lastPayment = request;
            if (payFailure != null) {
                throw payFailure;
            }
            return payResults.isEmpty() ? BillerResult.timeout() : payResults.poll();
        }

        @Override
        public BillerResult queryStatus(String paymentReference) {
            statusCalls.incrementAndGet();
            if (statusFailure != null) {
                throw statusFailure;
            }
            return statusResult;
        }
    }

    /** A clock the test moves forward, so minutes pass without waiting. */
    static final class MutableClock extends Clock {

        private Instant now = Instant.now();

        void advance(Duration step) {
            now = now.plus(step);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    static final class FakeCatalog implements BillerCatalog {

        final Map<UUID, BillerServiceView> services = new HashMap<>();

        @Override
        public Optional<BillerServiceView> findService(UUID serviceId) {
            return Optional.ofNullable(services.get(serviceId));
        }
    }
}
