package com.uni.paylink.payment.service;

import com.uni.paylink.EventPublisher;
import com.uni.paylink.FraudCheckService;
import com.uni.paylink.Money;
import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.PaymentEvent;
import com.uni.paylink.PaymentFailedEvent;
import com.uni.paylink.catalog.dto.BillerServiceView;
import com.uni.paylink.catalog.dto.ServiceFieldView;
import com.uni.paylink.catalog.service.BillerCatalog;
import com.uni.paylink.fees.service.CommissionService;
import com.uni.paylink.fees.service.FeeService;
import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.BillerPaymentRequest;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.FailureReason;
import com.uni.paylink.integration.dto.InquiryRequest;
import com.uni.paylink.integration.dto.InquiryResult;
import com.uni.paylink.integration.service.BillerAdapter;
import com.uni.paylink.integration.service.BillerAdapterRegistry;
import com.uni.paylink.integration.service.UnsupportedBillerException;
import com.uni.paylink.payment.dto.BillInquiryRequest;
import com.uni.paylink.payment.dto.BillQuote;
import com.uni.paylink.payment.dto.PayBillRequest;
import com.uni.paylink.payment.dto.PaymentDetailsView;
import com.uni.paylink.payment.dto.PaymentView;
import com.uni.paylink.payment.dto.StatusChangeView;
import com.uni.paylink.payment.entity.BillerOutcome;
import com.uni.paylink.payment.entity.OutcomeEffect;
import com.uni.paylink.payment.entity.Payment;
import com.uni.paylink.payment.entity.PaymentStatus;
import com.uni.paylink.payment.entity.PaymentStatusHistory;
import com.uni.paylink.payment.entity.TransitionSource;
import com.uni.paylink.payment.exception.BillAlreadyInFlightException;
import com.uni.paylink.payment.exception.BillNotFoundException;
import com.uni.paylink.payment.exception.BillerUnavailableException;
import com.uni.paylink.payment.exception.InvalidBillRequestException;
import com.uni.paylink.payment.exception.PaymentNotFoundException;
import com.uni.paylink.payment.exception.ServiceNotAvailableException;
import com.uni.paylink.payment.repository.PaymentRepository;
import com.uni.paylink.wallet.dto.CaptureSettlement;
import com.uni.paylink.wallet.dto.LedgerEntryView;
import com.uni.paylink.wallet.service.InsufficientFundsException;
import com.uni.paylink.wallet.service.WalletService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Payment Processing (US-09 to US-17): inquiry, then fraud check, hold, biller call, and capture,
 * release or Unknown.
 *
 * <p>Transactions are explicit because the biller call must sit outside them: a 10 second
 * timeout must not hold a database connection or a wallet lock. The flow is
 * <ol>
 *   <li>one transaction creates the payment, holds the total and marks it SENT_TO_BILLER, so a
 *       crash after it leaves a payment that may have been sent, never one that is refunded on
 *       a guess;</li>
 *   <li>the biller call, with no transaction;</li>
 *   <li>one transaction applies the answer: capture, release then refund, or Unknown with the
 *       money still held. What an answer means is decided by the payment's state (State pattern,
 *       {@code payment/entity/PaymentState}).</li>
 * </ol>
 *
 * <p>A TopUpNet callback is not trusted on its own: the endpoint has no user token, so the
 * payment only moves on what the biller's status query confirms (US-17).
 */
@Service
public class PaymentService {

    static final String INSUFFICIENT_FUNDS = "INSUFFICIENT_FUNDS";

    private static final Logger LOG = LoggerFactory.getLogger(PaymentService.class);
    private static final Duration VELOCITY_WINDOW = Duration.ofSeconds(60);
    private static final int MAX_ATTEMPTS = 3;

    private final PaymentRepository payments;
    private final BillerCatalog catalog;
    private final BillerAdapterRegistry billers;
    private final WalletService wallets;
    private final FeeService fees;
    private final CommissionService commissions;
    private final FraudCheckService fraud;
    private final EventPublisher events;
    private final TransactionOperations transactions;
    private final PaymentProperties properties;
    private final Clock clock;

    /**
     * Fraud checks and the event publisher come from other modules that may not be deployed yet
     * (fraud and notifications are built in parallel); until they are, payments run without them
     * and a warning says so at start-up.
     */
    @Autowired
    public PaymentService(PaymentRepository payments, BillerCatalog catalog, BillerAdapterRegistry billers,
            WalletService wallets, FeeService fees, CommissionService commissions,
            ObjectProvider<FraudCheckService> fraud, ObjectProvider<EventPublisher> events,
            PlatformTransactionManager transactionManager, PaymentProperties properties, Clock clock) {
        this(payments, catalog, billers, wallets, fees, commissions, fraud.getIfAvailable(),
                events.getIfAvailable(), new TransactionTemplate(transactionManager), properties, clock);
    }

    PaymentService(PaymentRepository payments, BillerCatalog catalog, BillerAdapterRegistry billers,
            WalletService wallets, FeeService fees, CommissionService commissions,
            FraudCheckService fraud, EventPublisher events, TransactionOperations transactions,
            PaymentProperties properties, Clock clock) {
        this.payments = Objects.requireNonNull(payments, "payments");
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.billers = Objects.requireNonNull(billers, "billers");
        this.wallets = Objects.requireNonNull(wallets, "wallets");
        this.fees = Objects.requireNonNull(fees, "fees");
        this.commissions = Objects.requireNonNull(commissions, "commissions");
        this.fraud = fraud;
        this.events = events;
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (fraud == null) {
            LOG.warn("No FraudCheckService bean: payments are processed without fraud checks");
        }
        if (events == null) {
            LOG.warn("No EventPublisher bean: payment events are not published");
        }
    }

    // ---- inquiry (US-07, US-09) ------------------------------------------------------------

    /** Amount, fee and total of a bill. Nothing is created and no money moves. */
    public BillQuote inquire(UUID customerId, BillInquiryRequest request) {
        Objects.requireNonNull(customerId, "customerId");
        BillerServiceView service = activeService(request.serviceId());
        Map<String, String> fields = knownFields(service, request.fields());
        String account = accountIdentifier(service, fields);
        BillerAdapter adapter = adapterFor(service);

        InquiryResult bill;
        try {
            bill = adapter.inquire(new InquiryRequest(adapter.code(), fields));
        } catch (RuntimeException unexpected) {
            LOG.warn("Inquiry to {} failed: {}", service.billerCode(), unexpected.toString());
            throw new BillerUnavailableException(service.billerCode());
        }
        if (!bill.found()) {
            FailureReason reason = bill.reason() == null ? FailureReason.UNKNOWN_ERROR : bill.reason();
            if (reason == FailureReason.BILLER_UNAVAILABLE) {
                throw new BillerUnavailableException(service.billerCode());
            }
            throw new BillNotFoundException(reason.name(), reason.message());
        }

        Money amount = request.amount() != null ? new Money(request.amount()) : bill.amountDue();
        if (amount == null) {
            throw new InvalidBillRequestException("amount", "is required for this service");
        }
        requireInRange(service, amount);
        Money fee = fees.quote(service.serviceCode(), amount).fee();
        return new BillQuote(service.serviceId(), service.billerCode(), service.serviceCode(), account,
                amount, fee, amount.add(fee), bill.billerReference());
    }

    // ---- payment (US-10 to US-14) ---------------------------------------------------------

    /**
     * Pays a bill from the customer's wallet. The same idempotency key with the same request
     * returns the stored result without a second charge (US-11); with a different request it is
     * a conflict (A-18).
     */
    public PaymentView pay(UUID customerId, String idempotencyKey, PayBillRequest request) {
        Objects.requireNonNull(customerId, "customerId");
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new InvalidBillRequestException("Idempotency-Key", "header is required");
        }
        BillerServiceView service = catalog.findService(request.serviceId())
                .orElseThrow(() -> new ServiceNotAvailableException(request.serviceId()));
        Map<String, String> fields = knownFields(service, request.fields());
        String account = accountIdentifier(service, fields);
        Money amount = new Money(request.amount());

        Optional<Payment> earlier = payments.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey);
        if (earlier.isPresent()) {
            earlier.get().assertSameRequestAs(service.billerId(), service.serviceId(), account, amount);
            return view(earlier.get(), service);
        }
        if (!service.active()) {
            throw new ServiceNotAvailableException(service.serviceId());
        }
        requireInRange(service, amount);
        BillerAdapter adapter = adapterFor(service);
        Money fee = fees.quote(service.serviceCode(), amount).fee();
        UUID walletId = wallets.getWalletId(customerId);
        NewPayment attempt = new NewPayment(newReference(), idempotencyKey, customerId, walletId, service,
                account, amount, fee);

        FraudCheckService.Decision decision = checkFraud(attempt);
        if (!decision.allowed()) {
            return view(reject(attempt, decision.rule(), decision.reason(), TransitionSource.FRAUD_CHECK), service);
        }

        Payment sent;
        try {
            sent = transactions.execute(status -> holdAndSend(attempt));
        } catch (InsufficientFundsException notEnough) {
            return view(reject(attempt, INSUFFICIENT_FUNDS,
                    "Your available balance does not cover " + amount.add(fee).amount() + " EGP",
                    TransitionSource.WALLET), service);
        } catch (DataIntegrityViolationException taken) {
            return view(afterUniqueConflict(attempt), service);
        }

        BillerOutcome outcome = callBiller(adapter,
                new BillerPaymentRequest(sent.getReference(), adapter.code(), fields, amount));
        TransitionSource source = outcome.kind() == BillerOutcome.Kind.NO_ANSWER
                ? TransitionSource.TIMEOUT : TransitionSource.BILLER_RESPONSE;
        return view(settle(sent.getReference(), outcome, source, service), service);
    }

    private Payment holdAndSend(NewPayment attempt) {
        // Stored first, so the two unique rules (idempotency key, one in-flight payment per bill)
        // are checked before any money moves; the hold is in the same transaction (ADR-0003).
        Payment payment = payments.save(attempt.initiate());
        wallets.hold(attempt.walletId(), payment.getId(), payment.getTotalAmount(), attempt.customerId());
        payment.transitionTo(PaymentStatus.FUNDS_HELD, TransitionSource.WALLET,
                "Held " + payment.getTotalAmount().amount() + " EGP in the wallet");
        payment.transitionTo(PaymentStatus.SENT_TO_BILLER, TransitionSource.SYSTEM,
                "Sent to " + attempt.service().billerCode());
        return payments.save(payment);
    }

    private Payment reject(NewPayment attempt, String code, String message, TransitionSource source) {
        Payment rejected;
        try {
            rejected = transactions.execute(status -> {
                Payment payment = attempt.initiate();
                payment.fail(PaymentStatus.REJECTED, source, code, message == null ? code : message);
                return payments.save(payment);
            });
        } catch (DataIntegrityViolationException taken) {
            return afterUniqueConflict(attempt);
        }
        publish(new PaymentFailedEvent(rejected.getId(), rejected.getReference(), rejected.getCustomerId(),
                attempt.service().billerCode(), rejected.getFailureCode(), rejected.getFailureMessage(),
                rejected.getBillAmount(), Instant.now(clock)));
        return rejected;
    }

    /** A unique rule fired: either the same key won a race (return it) or the bill is in flight. */
    private Payment afterUniqueConflict(NewPayment attempt) {
        Payment winner = payments.findByCustomerIdAndIdempotencyKey(attempt.customerId(), attempt.idempotencyKey())
                .orElseThrow(() -> new BillAlreadyInFlightException(attempt.account()));
        winner.assertSameRequestAs(attempt.service().billerId(), attempt.service().serviceId(),
                attempt.account(), attempt.amount());
        return winner;
    }

    private FraudCheckService.Decision checkFraud(NewPayment attempt) {
        if (fraud == null) {
            return FraudCheckService.Decision.allow();
        }
        Instant now = Instant.now(clock);
        Instant startOfDay = LocalDate.now(clock.withZone(properties.zone()))
                .atStartOfDay(properties.zone()).toInstant();
        Money spentToday = payments.sumDailyLimitTotalsSince(attempt.customerId(), startOfDay);
        long recent = payments.countCreatedSince(attempt.customerId(), now.minus(VELOCITY_WINDOW));
        return fraud.check(new FraudCheckService.Command(attempt.customerId(), attempt.walletId(),
                attempt.service().billerId(), attempt.service().serviceId(), attempt.account(),
                attempt.amount().add(attempt.fee()), spentToday, (int) recent, now));
    }

    private BillerOutcome callBiller(BillerAdapter adapter, BillerPaymentRequest request) {
        try {
            return outcomeOf(adapter.pay(request));
        } catch (RuntimeException afterSend) {
            // The request may have reached the biller: that is Unknown, never a failure (HC-02).
            LOG.warn("Biller {} threw while paying {}; the payment becomes Unknown: {}",
                    adapter.code(), request.paymentReference(), afterSend.toString());
            return BillerOutcome.noAnswer();
        }
    }

    // ---- biller answers: direct, callback (US-17) -------------------------------------------

    /**
     * TopUpNet callback (HC-06), reached through {@link PaymentCallbackListener}. A finished
     * payment ignores it and logs once; otherwise the biller's status query decides, so a forged
     * or stale callback cannot move money.
     */
    public void onBillerResult(String paymentReference, BillerResult claimed) {
        Objects.requireNonNull(claimed, "claimed");
        Optional<Payment> found = payments.findByReference(paymentReference);
        if (found.isEmpty()) {
            LOG.warn("Callback for unknown payment {} ignored", paymentReference);
            return;
        }
        Payment payment = found.get();
        if (payment.getStatus() != PaymentStatus.SENT_TO_BILLER && payment.getStatus() != PaymentStatus.UNKNOWN) {
            LOG.info("Duplicate or late callback for {} ignored: the payment is already {}",
                    paymentReference, payment.getStatus());
            return;
        }
        if (claimed.billerReference() != null && payment.getBillerReference() != null
                && !claimed.billerReference().equals(payment.getBillerReference())) {
            LOG.warn("Callback for {} names transaction {} but the payment has {}; ignored",
                    paymentReference, claimed.billerReference(), payment.getBillerReference());
            return;
        }
        BillerServiceView service = catalog.findService(payment.getServiceId()).orElse(null);
        if (service == null) {
            LOG.warn("Callback for {} ignored: its service {} is not in the catalog",
                    paymentReference, payment.getServiceId());
            return;
        }
        BillerOutcome confirmed;
        try {
            confirmed = outcomeOf(adapterFor(service).queryStatus(paymentReference));
        } catch (RuntimeException unexpected) {
            LOG.warn("Status query for {} failed; callback not applied: {}", paymentReference, unexpected.toString());
            return;
        }
        if (confirmed.kind() == BillerOutcome.Kind.ACCEPTED || confirmed.kind() == BillerOutcome.Kind.NO_ANSWER) {
            LOG.info("Callback for {} said {} but the biller has not confirmed it yet; waiting",
                    paymentReference, claimed.status());
            return;
        }
        settle(paymentReference, confirmed, TransitionSource.CALLBACK, service);
    }

    /** Applies an outcome in its own transaction, retrying when another writer got there first. */
    private Payment settle(String reference, BillerOutcome outcome, TransitionSource source,
            BillerServiceView service) {
        for (int attempt = 1;; attempt++) {
            try {
                return transactions.execute(status -> applyOutcome(reference, outcome, source, service));
            } catch (OptimisticLockingFailureException concurrent) {
                if (attempt == MAX_ATTEMPTS) {
                    throw concurrent;
                }
                LOG.info("Payment {} changed while applying {}; reading it again", reference, outcome.kind());
            }
        }
    }

    private Payment applyOutcome(String reference, BillerOutcome outcome, TransitionSource source,
            BillerServiceView service) {
        Payment payment = payments.findByReference(reference)
                .orElseThrow(() -> new PaymentNotFoundException(reference));
        String referenceBefore = payment.getBillerReference();
        OutcomeEffect effect = payment.applyBillerOutcome(outcome, source);
        switch (effect) {
            case IGNORED -> {
                LOG.info("{} for {} ignored: the payment is already {}", outcome.kind(), reference,
                        payment.getStatus());
                return payment;
            }
            case WAIT -> {
                if (Objects.equals(referenceBefore, payment.getBillerReference())) {
                    return payment;
                }
            }
            case CAPTURE -> wallets.capture(payment.getId(), settlementOf(payment), WalletService.SYSTEM_ACTOR_ID);
            case RELEASE -> {
                wallets.release(payment.getId(), WalletService.SYSTEM_ACTOR_ID);
                payment.markRefunded("Hold released to the wallet");
            }
            case KEEP_HOLD -> payment.scheduleRetry(Instant.now(clock).plus(properties.firstRequeryDelay()));
            default -> throw new IllegalStateException("Unhandled effect " + effect);
        }
        Payment saved = payments.save(payment);
        if (effect == OutcomeEffect.CAPTURE) {
            publish(new PaymentCompletedEvent(saved.getId(), saved.getReference(), saved.getCustomerId(),
                    saved.getAgentId(), service.billerCode(), service.serviceCode(), saved.getBillAmount(),
                    saved.getFee(), saved.getTotalAmount(), saved.getCompletedAt()));
        } else if (effect == OutcomeEffect.RELEASE) {
            publish(new PaymentFailedEvent(saved.getId(), saved.getReference(), saved.getCustomerId(),
                    service.billerCode(), saved.getFailureCode(), saved.getFailureMessage(),
                    saved.getBillAmount(), Instant.now(clock)));
        }
        return saved;
    }

    private CaptureSettlement settlementOf(Payment payment) {
        if (!payment.isAgentPayment()) {
            return new CaptureSettlement(payment.getFee(), Money.ZERO, null);
        }
        return new CaptureSettlement(payment.getFee(), commissions.commission(payment.getFee()),
                payment.getAgentId());
    }

    /** Translation from the integration module's result; the aggregate never sees BillerResult. */
    static BillerOutcome outcomeOf(BillerResult result) {
        if (result == null || result.status() == null) {
            return BillerOutcome.noAnswer();
        }
        return switch (result.status()) {
            case SUCCESS -> BillerOutcome.confirmed(result.billerReference());
            case FAILED -> {
                FailureReason reason = result.reason() == null ? FailureReason.UNKNOWN_ERROR : result.reason();
                yield BillerOutcome.refused(reason.name(), reason.message());
            }
            case PENDING -> BillerOutcome.accepted(result.billerReference());
            case TIMEOUT -> BillerOutcome.noAnswer();
        };
    }

    // ---- reading (US-15, NFR-08) ----------------------------------------------------------

    /** A customer's own payment; someone else's reference reads as not found. */
    public PaymentView findForCustomer(UUID customerId, String reference) {
        Payment payment = payments.findByReference(reference)
                .filter(found -> found.getCustomerId().equals(customerId))
                .orElseThrow(() -> new PaymentNotFoundException(reference));
        return view(payment, catalog.findService(payment.getServiceId()).orElse(null));
    }

    /** Support search by reference (FR-20): the payment, its full history and its ledger entries. */
    public PaymentDetailsView findForSupport(String reference) {
        Payment payment = payments.findByReference(reference)
                .orElseThrow(() -> new PaymentNotFoundException(reference));
        List<StatusChangeView> history = payment.getHistory().stream().map(PaymentService::change).toList();
        List<LedgerEntryView> ledger = wallets.getTransactionHistory(payment.getWalletId()).stream()
                .filter(entry -> payment.getId().equals(entry.paymentId()))
                .toList();
        return new PaymentDetailsView(view(payment, catalog.findService(payment.getServiceId()).orElse(null)),
                payment.getCustomerId(), payment.getWalletId(), history, ledger);
    }

    private static StatusChangeView change(PaymentStatusHistory entry) {
        return new StatusChangeView(entry.fromStatus() == null ? null : entry.fromStatus().name(),
                entry.toStatus().name(), entry.source().name(), entry.reason(), entry.createdAt());
    }

    private static PaymentView view(Payment payment, BillerServiceView service) {
        return new PaymentView(payment.getId(), payment.getReference(), payment.getStatus().name(),
                service == null ? null : service.billerCode(), service == null ? null : service.serviceCode(),
                payment.getAccountIdentifier(), payment.getBillAmount(), payment.getFee(),
                payment.getTotalAmount(), payment.getBillerReference(), payment.getFailureCode(),
                payment.getFailureMessage(), messageFor(payment), payment.getCreatedAt(),
                payment.getCompletedAt());
    }

    /** The sentence the customer sees for each status (HC-02: Unknown is "being processed"). */
    private static String messageFor(Payment payment) {
        return switch (payment.getStatus()) {
            case INITIATED, FUNDS_HELD, SENT_TO_BILLER -> "Your payment is being processed by the biller.";
            case UNKNOWN -> "Your payment is being processed. The money stays reserved until the biller confirms it.";
            case COMPLETED -> "Your payment is complete.";
            case FAILED -> "Your payment failed: " + payment.getFailureMessage();
            case REFUNDED -> "Your payment failed: " + payment.getFailureMessage()
                    + ". The money is back in your wallet.";
            case REJECTED -> "Your payment was rejected: " + payment.getFailureMessage();
        };
    }

    // ---- catalog rules (US-06, US-07) ------------------------------------------------------

    private BillerServiceView activeService(UUID serviceId) {
        return catalog.findService(serviceId)
                .filter(BillerServiceView::active)
                .orElseThrow(() -> new ServiceNotAvailableException(serviceId));
    }

    /** The service's own fields only, so stray keys and null values never reach a biller. */
    private static Map<String, String> knownFields(BillerServiceView service, Map<String, String> sent) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (ServiceFieldView field : service.fields()) {
            String value = sent == null ? null : sent.get(field.name());
            if (value != null && !value.isBlank()) {
                fields.put(field.name(), value.trim());
            }
        }
        return fields;
    }

    /**
     * Checks every field (US-07: a missing one is named) and returns the first field's value, the
     * identifier of the bill (meter, account or phone number).
     */
    private static String accountIdentifier(BillerServiceView service, Map<String, String> fields) {
        for (ServiceFieldView field : service.fields()) {
            String value = fields.get(field.name());
            if (value == null) {
                if (field.required()) {
                    throw new InvalidBillRequestException(field.name(), "is required");
                }
                continue;
            }
            if (field.pattern() != null && !Pattern.matches(field.pattern(), value)) {
                throw new InvalidBillRequestException(field.name(), "has an invalid format");
            }
        }
        return service.fields().stream()
                .map(field -> fields.get(field.name()))
                .filter(Objects::nonNull)
                .findFirst()
                .orElseThrow(() -> new InvalidBillRequestException("fields", "must identify the bill"));
    }

    private static void requireInRange(BillerServiceView service, Money amount) {
        if (amount.compareTo(service.minAmount()) < 0 || amount.isGreaterThan(service.maxAmount())) {
            throw new InvalidBillRequestException("amount", "must be between "
                    + service.minAmount().amount() + " and " + service.maxAmount().amount() + " EGP");
        }
    }

    private BillerAdapter adapterFor(BillerServiceView service) {
        try {
            return billers.get(BillerCode.valueOf(service.billerCode()));
        } catch (IllegalArgumentException | UnsupportedBillerException noAdapter) {
            throw new ServiceNotAvailableException(service.serviceId());
        }
    }

    private void publish(PaymentEvent event) {
        if (events != null) {
            events.publish(event);
        }
    }

    private static String newReference() {
        return "PL-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
    }

    /** Everything decided about a new payment before it is stored. */
    private record NewPayment(String reference, String idempotencyKey, UUID customerId, UUID walletId,
            BillerServiceView service, String account, Money amount, Money fee) {

        Payment initiate() {
            return Payment.initiate(reference, idempotencyKey, customerId, walletId, null,
                    service.billerId(), service.serviceId(), account, amount, fee);
        }
    }
}
