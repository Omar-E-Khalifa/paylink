package com.uni.paylink.payment.service;

import com.uni.paylink.EventPublisher;
import com.uni.paylink.FraudCheckService;
import com.uni.paylink.Money;
import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.PaymentEvent;
import com.uni.paylink.PaymentFailedEvent;
import com.uni.paylink.catalog.dto.BillerServiceView;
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
import com.uni.paylink.payment.dto.AgentCodeView;
import com.uni.paylink.payment.dto.AgentPayRequest;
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
import com.uni.paylink.payment.exception.InvalidConfirmationCodeException;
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
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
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
    private final AgentConfirmationCodes agentCodes;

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
        this.agentCodes = new AgentConfirmationCodes(properties.agentCodeSecret(),
                properties.agentCodeValidity(), clock);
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
        RequestedBill bill = RequestedBill.of(activeService(request.serviceId()), request.fields());
        BillerServiceView service = bill.service();
        BillerAdapter adapter = adapterFor(service);

        InquiryResult answer;
        try {
            answer = adapter.inquire(new InquiryRequest(adapter.code(), bill.fields()));
        } catch (RuntimeException unexpected) {
            LOG.warn("Inquiry to {} failed: {}", service.billerCode(), unexpected.toString());
            throw new BillerUnavailableException(service.billerCode());
        }
        if (!answer.found()) {
            FailureReason reason = answer.reason() == null ? FailureReason.UNKNOWN_ERROR : answer.reason();
            if (reason == FailureReason.BILLER_UNAVAILABLE) {
                throw new BillerUnavailableException(service.billerCode());
            }
            throw new BillNotFoundException(reason.name(), reason.message());
        }

        Money amount = request.amount() != null ? new Money(request.amount()) : answer.amountDue();
        if (amount == null) {
            throw new InvalidBillRequestException("amount", "is required for this service");
        }
        BillInputRules.requireInRange(service, amount);
        Money fee = fees.quote(service.serviceCode(), amount).fee();
        return new BillQuote(service.serviceId(), service.billerCode(), service.serviceCode(), bill.account(),
                amount, fee, amount.add(fee), answer.billerReference());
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
        RequestedBill bill = RequestedBill.of(anyService(request.serviceId()), request.fields());
        return pay(customerId, null, idempotencyKey, bill, new Money(request.amount()));
    }

    private PaymentView pay(UUID customerId, UUID agentId, String idempotencyKey, RequestedBill bill,
            Money amount) {
        BillerServiceView service = bill.service();
        String account = bill.account();
        Optional<Payment> earlier = payments.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey);
        if (earlier.isPresent()) {
            earlier.get().assertSameRequestAs(service.billerId(), service.serviceId(), account, amount);
            return view(earlier.get(), service);
        }
        if (!service.active()) {
            throw new ServiceNotAvailableException(service.serviceId());
        }
        BillInputRules.requireInRange(service, amount);
        BillerAdapter adapter = adapterFor(service);
        Money fee = fees.quote(service.serviceCode(), amount).fee();
        UUID walletId = wallets.getWalletId(customerId);
        NewPayment attempt = new NewPayment(newReference(), idempotencyKey, customerId, walletId, agentId,
                service, account, amount, fee);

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
                new BillerPaymentRequest(sent.getReference(), adapter.code(), bill.fields(), amount));
        TransitionSource source = outcome.kind() == BillerOutcome.Kind.NO_ANSWER
                ? TransitionSource.TIMEOUT : TransitionSource.BILLER_RESPONSE;
        return view(settle(sent.getReference(), outcome, source, service), service);
    }

    // ---- agent payments (FR-17, US-20, A-08) ------------------------------------------------

    /**
     * The customer confirms one payment an agent will make for them: this bill, this amount.
     * The code goes to the agent by word of mouth; nothing is stored and no money moves.
     */
    public AgentCodeView issueAgentCode(UUID customerId, PayBillRequest request) {
        Objects.requireNonNull(customerId, "customerId");
        RequestedBill bill = RequestedBill.of(activeService(request.serviceId()), request.fields());
        Money amount = new Money(request.amount());
        BillInputRules.requireInRange(bill.service(), amount);
        return agentCodes.issue(customerId, bill.service().serviceId(), bill.account(), amount);
    }

    /**
     * An agent pays from the customer's wallet with the customer's code; the agent earns the
     * commission when the payment completes. A wrong code is refused before anything is
     * stored, so an agent cannot create payments, holds or velocity blocks on a stranger's
     * account. The code is the idempotency key: sending it again returns the first result.
     */
    public PaymentView payAsAgent(UUID agentId, AgentPayRequest request) {
        Objects.requireNonNull(agentId, "agentId");
        RequestedBill bill = RequestedBill.of(anyService(request.serviceId()), request.fields());
        BillerServiceView service = bill.service();
        String account = bill.account();
        Money amount = new Money(request.amount());
        String idempotencyKey = "agent:" + agentId + ":" + request.confirmationCode();

        Optional<Payment> earlier = payments.findByCustomerIdAndIdempotencyKey(request.customerId(), idempotencyKey);
        if (earlier.isPresent()) {
            earlier.get().assertSameRequestAs(service.billerId(), service.serviceId(), account, amount);
            return view(earlier.get(), service);
        }
        agentCodes.requireNotLocked(agentId);
        if (!agentCodes.confirms(request.confirmationCode(), request.customerId(), service.serviceId(), account,
                amount)) {
            agentCodes.recordWrongCode(agentId);
            LOG.warn("Agent {} sent a wrong confirmation code for customer {}", agentId, request.customerId());
            throw new InvalidConfirmationCodeException();
        }
        return pay(request.customerId(), agentId, idempotencyKey, bill, amount);
    }

    /** A payment the agent made; any other reference reads as not found. */
    public PaymentView findForAgent(UUID agentId, String reference) {
        Payment payment = payments.findByReference(reference)
                .filter(found -> agentId.equals(found.getAgentId()))
                .orElseThrow(() -> new PaymentNotFoundException(reference));
        return view(payment, catalog.findService(payment.getServiceId()).orElse(null));
    }

    private Payment holdAndSend(NewPayment attempt) {
        // Stored first, so the two unique rules (idempotency key, one in-flight payment per bill)
        // are checked before any money moves; the hold is in the same transaction (ADR-0003).
        Payment payment = payments.save(attempt.initiate());
        UUID actor = attempt.agentId() == null ? attempt.customerId() : attempt.agentId();
        wallets.hold(attempt.walletId(), payment.getId(), payment.getTotalAmount(), actor);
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

    /**
     * Applies an outcome in its own transaction, retrying when another writer got there first.
     * The domain event is published after {@code transactions.execute} has completed, so the
     * payment transaction has returned its connection before a listener opens its own
     * {@code REQUIRES_NEW} transaction (the AFTER_COMMIT hook would otherwise hold the outer
     * connection while waiting for a second one and deadlock a small connection pool).
     */
    private Payment settle(String reference, BillerOutcome outcome, TransitionSource source,
            BillerServiceView service) {
        return withRetries(reference, outcome.kind().name(), () -> {
            SettledPayment settled = transactions.execute(
                    status -> applyOutcome(reference, outcome, source, service));
            if (settled.event() != null) {
                publish(settled.event());
            }
            return settled.payment();
        });
    }

    private record SettledPayment(Payment payment, PaymentEvent event) {
    }

    /** Optimistic locking: another writer moved the payment first, so read it again and retry. */
    private Payment withRetries(String reference, String what, Supplier<Payment> work) {
        for (int attempt = 1;; attempt++) {
            try {
                return work.get();
            } catch (OptimisticLockingFailureException concurrent) {
                if (attempt == MAX_ATTEMPTS) {
                    throw concurrent;
                }
                LOG.info("Payment {} changed while applying {}; reading it again", reference, what);
            }
        }
    }

    private SettledPayment applyOutcome(String reference, BillerOutcome outcome, TransitionSource source,
            BillerServiceView service) {
        Payment payment = payments.findByReference(reference)
                .orElseThrow(() -> new PaymentNotFoundException(reference));
        String referenceBefore = payment.getBillerReference();
        OutcomeEffect effect = payment.applyBillerOutcome(outcome, source);
        switch (effect) {
            case IGNORED -> {
                LOG.info("{} for {} ignored: the payment is already {}", outcome.kind(), reference,
                        payment.getStatus());
                return new SettledPayment(payment, null);
            }
            case WAIT -> {
                if (Objects.equals(referenceBefore, payment.getBillerReference())) {
                    return new SettledPayment(payment, null);
                }
            }
            case CAPTURE -> wallets.capture(payment.getId(), settlementOf(payment), WalletService.SYSTEM_ACTOR_ID);
            case RELEASE -> {
                wallets.release(payment.getId(), WalletService.SYSTEM_ACTOR_ID);
                payment.markRefunded("Hold released to the wallet");
            }
            case KEEP_HOLD -> payment.scheduleRetry(nextRequeryAt(payment, Instant.now(clock)));
            default -> throw new IllegalStateException("Unhandled effect " + effect);
        }
        Payment saved = payments.save(payment);
        PaymentEvent event = null;
        if (effect == OutcomeEffect.CAPTURE) {
            event = new PaymentCompletedEvent(saved.getId(), saved.getReference(), saved.getCustomerId(),
                    saved.getAgentId(), service.billerCode(), service.serviceCode(), saved.getBillAmount(),
                    saved.getFee(), saved.getTotalAmount(), saved.getCompletedAt());
        } else if (effect == OutcomeEffect.RELEASE) {
            event = new PaymentFailedEvent(saved.getId(), saved.getReference(), saved.getCustomerId(),
                    service.billerCode(), saved.getFailureCode(), saved.getFailureMessage(),
                    saved.getBillAmount(), Instant.now(clock));
        }
        return new SettledPayment(saved, event);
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

    // ---- Unknown re-query (FR-13, US-16, A-11), run by UnknownPaymentRequeryJob --------------

    /** Unknown payments whose next re-query is due. */
    List<String> dueForRequery() {
        return payments.findByStatusAndNextRetryAtBefore(PaymentStatus.UNKNOWN, Instant.now(clock)).stream()
                .map(Payment::getReference)
                .toList();
    }

    /** Payments the biller accepted but did not answer within the callback wait (A-11). */
    List<String> waitingTooLong() {
        Instant sentBefore = Instant.now(clock).minus(properties.callbackWait());
        return payments.findByStatusAndSentAtBefore(PaymentStatus.SENT_TO_BILLER, sentBefore).stream()
                .map(Payment::getReference)
                .toList();
    }

    /**
     * Asks the biller about an Unknown payment. Only a definite answer moves it (capture, or
     * release and refund); anything else counts as an attempt and schedules the next one. After
     * the last attempt the payment stays Unknown with the money held, for reconciliation.
     */
    void requery(String reference) {
        Payment payment = load(reference);
        if (payment.getStatus() != PaymentStatus.UNKNOWN) {
            return;
        }
        BillerServiceView service = serviceOf(payment);
        BillerOutcome answer;
        try {
            answer = outcomeOf(adapterFor(service).queryStatus(reference));
        } catch (RuntimeException unexpected) {
            LOG.warn("Re-query of {} failed: {}", reference, unexpected.toString());
            answer = BillerOutcome.noAnswer();
        }
        if (answer.kind() == BillerOutcome.Kind.CONFIRMED || answer.kind() == BillerOutcome.Kind.REFUSED) {
            settle(reference, answer, TransitionSource.RETRY, service);
            return;
        }
        withRetries(reference, "a re-query attempt", () -> transactions.execute(status -> countAttempt(reference)));
    }

    private Payment countAttempt(String reference) {
        Payment payment = load(reference);
        if (payment.getStatus() != PaymentStatus.UNKNOWN) {
            return payment;
        }
        payment.registerRetryAttempt();
        Instant next = nextRequeryAt(payment, Instant.now(clock));
        payment.scheduleRetry(next);
        if (next == null) {
            LOG.info("Payment {} is still Unknown after {} re-queries; it waits for reconciliation"
                    + " with the money held", reference, payment.getRetryCount());
        }
        return payments.save(payment);
    }

    /** A-11: the callback never came, so the payment is Unknown from now on and gets re-queried. */
    void stopWaiting(String reference) {
        Payment payment = load(reference);
        if (payment.getStatus() == PaymentStatus.SENT_TO_BILLER) {
            settle(reference, BillerOutcome.noAnswer(), TransitionSource.TIMEOUT, serviceOf(payment));
        }
    }

    /**
     * Re-query times count from the moment the payment became Unknown (1, 5 and 15 minutes with
     * the default delays), however late the job ran; null when the attempts are used up.
     */
    private Instant nextRequeryAt(Payment payment, Instant now) {
        List<Duration> delays = properties.requeryDelays();
        int done = payment.getRetryCount();
        if (done >= delays.size()) {
            return null;
        }
        Instant previous = payment.getNextRetryAt();
        if (done == 0 || previous == null) {
            return now.plus(delays.get(done));
        }
        return previous.plus(delays.get(done).minus(delays.get(done - 1)));
    }

    private Payment load(String reference) {
        return payments.findByReference(reference).orElseThrow(() -> new PaymentNotFoundException(reference));
    }

    private BillerServiceView serviceOf(Payment payment) {
        return catalog.findService(payment.getServiceId()).orElseThrow(() -> new IllegalStateException(
                "Service " + payment.getServiceId() + " of payment " + payment.getReference() + " is not in the catalog"));
    }

    // ---- reconciliation (FR-26, US-25) -----------------------------------------------------

    /**
     * A payment as reconciliation needs it, looked up by its customer-facing reference. Open to
     * the reconciliation module through this service port: it never sees the aggregate or table.
     */
    public Optional<PaymentView> findForReconciliation(String reference) {
        return payments.findByReference(reference)
                .map(payment -> viewForReconciliation(payment));
    }

    /** Every payment still Unknown for one biller; these wait for the daily settlement file. */
    public List<PaymentView> unknownPaymentsForBiller(String billerCode) {
        return payments.findByStatus(PaymentStatus.UNKNOWN).stream()
                .map(this::viewForReconciliation)
                .filter(view -> billerCode.equals(view.billerCode()))
                .toList();
    }

    /**
     * The settlement file lists an Unknown payment as received: capture its hold and complete it
     * (US-25). Any other status is left alone, so a repeated settlement line never captures twice.
     */
    public PaymentView reconcileAsReceived(String reference, String billerReference) {
        Payment payment = load(reference);
        if (payment.getStatus() != PaymentStatus.UNKNOWN) {
            return viewForReconciliation(payment);
        }
        return viewForReconciliation(settle(reference, BillerOutcome.confirmed(billerReference),
                TransitionSource.RECONCILIATION, serviceOf(payment)));
    }

    /**
     * The settlement file does not list an Unknown payment: mark it Failed and release the hold
     * (US-25). The biller never received it, so the customer's money returns to the wallet.
     */
    public PaymentView reconcileAsNotFound(String reference) {
        Payment payment = load(reference);
        if (payment.getStatus() != PaymentStatus.UNKNOWN) {
            return viewForReconciliation(payment);
        }
        return viewForReconciliation(settle(reference,
                BillerOutcome.refused("SETTLEMENT_NOT_RECEIVED",
                        "The biller's settlement file did not list this payment"),
                TransitionSource.RECONCILIATION, serviceOf(payment)));
    }

    private PaymentView viewForReconciliation(Payment payment) {
        return view(payment, catalog.findService(payment.getServiceId()).orElse(null));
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

    // ---- catalog (US-06) --------------------------------------------------------------------

    /** Any catalog service, disabled ones too: a replay of an old request must still be answered. */
    private BillerServiceView anyService(UUID serviceId) {
        return catalog.findService(serviceId).orElseThrow(() -> new ServiceNotAvailableException(serviceId));
    }

    private BillerServiceView activeService(UUID serviceId) {
        return catalog.findService(serviceId)
                .filter(BillerServiceView::active)
                .orElseThrow(() -> new ServiceNotAvailableException(serviceId));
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
            UUID agentId, BillerServiceView service, String account, Money amount, Money fee) {

        Payment initiate() {
            return Payment.initiate(reference, idempotencyKey, customerId, walletId, agentId,
                    service.billerId(), service.serviceId(), account, amount, fee);
        }
    }
}
