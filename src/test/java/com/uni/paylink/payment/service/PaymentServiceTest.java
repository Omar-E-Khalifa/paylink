package com.uni.paylink.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.EventPublisher;
import com.uni.paylink.FraudCheckService;
import com.uni.paylink.Money;
import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.PaymentEvent;
import com.uni.paylink.PaymentFailedEvent;
import com.uni.paylink.catalog.dto.BillerServiceView;
import com.uni.paylink.catalog.dto.ServiceFieldView;
import com.uni.paylink.fees.dto.FeeQuote;
import com.uni.paylink.fees.service.CommissionService;
import com.uni.paylink.fees.service.FeeService;
import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.FailureReason;
import com.uni.paylink.integration.dto.InquiryResult;
import com.uni.paylink.integration.service.BillerAdapterRegistry;
import com.uni.paylink.payment.dto.BillInquiryRequest;
import com.uni.paylink.payment.dto.BillQuote;
import com.uni.paylink.payment.dto.PayBillRequest;
import com.uni.paylink.payment.dto.PaymentDetailsView;
import com.uni.paylink.payment.dto.PaymentView;
import com.uni.paylink.payment.dto.StatusChangeView;
import com.uni.paylink.payment.exception.BillAlreadyInFlightException;
import com.uni.paylink.payment.exception.BillNotFoundException;
import com.uni.paylink.payment.exception.DuplicateRequestConflictException;
import com.uni.paylink.payment.exception.InvalidBillRequestException;
import com.uni.paylink.payment.exception.PaymentNotFoundException;
import com.uni.paylink.payment.exception.ServiceNotAvailableException;
import com.uni.paylink.payment.service.PaymentTestDoubles.FakeCatalog;
import com.uni.paylink.payment.service.PaymentTestDoubles.FakeWallet;
import com.uni.paylink.payment.service.PaymentTestDoubles.InMemoryPayments;
import com.uni.paylink.payment.service.PaymentTestDoubles.ScriptedBiller;
import com.uni.paylink.wallet.dto.CaptureSettlement;
import com.uni.paylink.wallet.dto.WalletBalance;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Payment Processing end to end inside the module: fraud, hold, biller, then capture, release or
 * Unknown (brief 2.5). Wallet, catalog and billers are in-memory doubles with real balances.
 */
class PaymentServiceTest {

    private static final UUID ELECTRICITY = UUID.fromString("11000000-0000-0000-0000-000000000001");
    private static final UUID WATER = UUID.fromString("11000000-0000-0000-0000-000000000002");
    private static final UUID MOBILE = UUID.fromString("11000000-0000-0000-0000-000000000003");
    private static final UUID RETIRED = UUID.fromString("11000000-0000-0000-0000-000000000009");

    private final List<String> journal = new ArrayList<>();
    private final InMemoryPayments payments = new InMemoryPayments();
    private final FakeWallet wallet = new FakeWallet(journal);
    private final FakeCatalog catalog = new FakeCatalog();
    private final ScriptedBiller electroCo = new ScriptedBiller(BillerCode.ELECTROCO, journal);
    private final ScriptedBiller aquaCo = new ScriptedBiller(BillerCode.AQUACO, journal);
    private final ScriptedBiller topUpNet = new ScriptedBiller(BillerCode.TOPUPNET, journal);
    private final List<PaymentEvent> events = new ArrayList<>();
    private final AtomicReference<FraudCheckService.Command> fraudSaw = new AtomicReference<>();
    private FraudCheckService.Decision fraudDecision = FraudCheckService.Decision.allow();

    private final UUID customer = UUID.randomUUID();
    private PaymentService service;

    private static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }

    private static BillerServiceView service(UUID id, String billerCode, String serviceCode,
            boolean active, ServiceFieldView field) {
        return new BillerServiceView(UUID.nameUUIDFromBytes(billerCode.getBytes()), billerCode,
                billerCode, id, serviceCode, serviceCode, egp("5.00"), egp("10000.00"), active,
                List.of(field));
    }

    @BeforeEach
    void setUp() {
        catalog.services.put(ELECTRICITY, service(ELECTRICITY, "ELECTROCO", "ELECTRICITY", true,
                new ServiceFieldView("meterNumber", "Meter number", true, "^[0-9]{6,20}$")));
        catalog.services.put(WATER, service(WATER, "AQUACO", "WATER", true,
                new ServiceFieldView("accountNumber", "Account number", true, "^[0-9]{3,20}$")));
        catalog.services.put(MOBILE, service(MOBILE, "TOPUPNET", "MOBILE", true,
                new ServiceFieldView("phoneNumber", "Phone number", true, "^01[0125][0-9]{8}$")));
        catalog.services.put(RETIRED, service(RETIRED, "ELECTROCO", "ELECTRICITY", false,
                new ServiceFieldView("meterNumber", "Meter number", true, null)));
        electroCo.inquiry = InquiryResult.found(egp("350.00"), "EC-BILL-1");
        aquaCo.inquiry = InquiryResult.found(egp("120.00"), "AQ-BILL-1");
        topUpNet.inquiry = new InquiryResult(true, null, null, null, null);
        wallet.open(customer, "1000.00");

        FeeService fees = new FeeService(null, null, null, null, Clock.systemUTC()) {
            @Override
            public FeeQuote quote(String serviceCode, Money amount) {
                Money fee = "MOBILE".equals(serviceCode) ? egp("1.00") : egp("2.50");
                return new FeeQuote(serviceCode, amount, fee, fee.percentage(new BigDecimal("40")));
            }
        };
        FraudCheckService fraud = command -> {
            fraudSaw.set(command);
            return fraudDecision;
        };
        EventPublisher publisher = events::add;
        service = new PaymentService(payments, catalog,
                new BillerAdapterRegistry(List.of(electroCo, aquaCo, topUpNet)), wallet, fees,
                new CommissionService(new BigDecimal("0.40")), fraud, publisher,
                payments.transactions(),
                new PaymentProperties("Africa/Cairo",
                        List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15))),
                Clock.systemUTC());
    }

    private PaymentView pay(String key, UUID serviceId, String field, String value, String amount) {
        return service.pay(customer, key, new PayBillRequest(serviceId, Map.of(field, value),
                new BigDecimal(amount)));
    }

    private PaymentView payElectricity(String key, String meter, String amount) {
        return pay(key, ELECTRICITY, "meterNumber", meter, amount);
    }

    private WalletBalance balance() {
        return wallet.getBalance(wallet.getWalletId(customer));
    }

    private List<String> statuses(String reference) {
        return service.findForSupport(reference).history().stream()
                .map(StatusChangeView::toStatus).toList();
    }

    // ---- US-07 / US-09: inquiry --------------------------------------------------------------

    @Test
    void inquiryShowsTheBillTheFeeAndTheTotal() {
        BillQuote quote = service.inquire(customer, new BillInquiryRequest(ELECTRICITY,
                Map.of("meterNumber", "123456"), null));

        assertEquals(egp("350.00"), quote.billAmount());
        assertEquals(egp("2.50"), quote.fee());
        assertEquals(egp("352.50"), quote.totalAmount());
        assertEquals("ELECTROCO", quote.billerCode());
        assertEquals("123456", quote.accountIdentifier());
        assertTrue(payments.rows.isEmpty(), "an inquiry never creates a payment");
    }

    @Test
    void inquiryNamesTheMissingField() {
        InvalidBillRequestException missing = assertThrows(InvalidBillRequestException.class,
                () -> service.inquire(customer, new BillInquiryRequest(ELECTRICITY, Map.of(), null)));

        assertEquals("meterNumber", missing.field());
    }

    @Test
    void inquiryRejectsAFieldWithTheWrongFormat() {
        InvalidBillRequestException wrong = assertThrows(InvalidBillRequestException.class,
                () -> service.inquire(customer, new BillInquiryRequest(ELECTRICITY,
                        Map.of("meterNumber", "12ab"), null)));

        assertEquals("meterNumber", wrong.field());
    }

    @Test
    void inquiryForAnInvalidMeterIsAClearErrorAndCreatesNoPayment() {
        electroCo.inquiry = InquiryResult.notFound(FailureReason.INVALID_ACCOUNT, "EC_METER_NOT_FOUND");

        BillNotFoundException error = assertThrows(BillNotFoundException.class,
                () -> service.inquire(customer, new BillInquiryRequest(ELECTRICITY,
                        Map.of("meterNumber", "999999"), null)));

        assertEquals("INVALID_ACCOUNT", error.code());
        assertTrue(payments.rows.isEmpty());
    }

    @Test
    void aTopUpInquiryUsesTheAmountTheCustomerChose() {
        BillQuote quote = service.inquire(customer, new BillInquiryRequest(MOBILE,
                Map.of("phoneNumber", "01012345678"), new BigDecimal("50")));

        assertEquals(egp("51.00"), quote.totalAmount());
        assertThrows(InvalidBillRequestException.class, () -> service.inquire(customer,
                new BillInquiryRequest(MOBILE, Map.of("phoneNumber", "01012345678"), null)));
    }

    // ---- US-10: pay from the wallet ----------------------------------------------------------

    @Test
    void paysABillHoldingTheTotalBeforeTheBillerIsCalled() {
        electroCo.payResults.add(BillerResult.success("EC-778"));

        PaymentView paid = payElectricity("key-1", "123456", "350.00");

        assertEquals("COMPLETED", paid.status());
        assertEquals(List.of("hold 352.50", "pay ELECTROCO", "capture"), journal);
        assertEquals(new WalletBalance(egp("647.50"), egp("0.00")), balance());
        CaptureSettlement settlement = wallet.captures.get(paid.id());
        assertEquals(egp("2.50"), settlement.fee());
        assertEquals(Money.ZERO, settlement.agentCommission());
        assertEquals(List.of("INITIATED", "FUNDS_HELD", "SENT_TO_BILLER", "COMPLETED"),
                statuses(paid.reference()));
        assertEquals(paid.reference(), electroCo.lastPayment.paymentReference());
        assertEquals(egp("350.00"), electroCo.lastPayment.amount());
        assertEquals(Map.of("meterNumber", "123456"), electroCo.lastPayment.fields());
        assertEquals("EC-778", paid.billerReference());
        PaymentCompletedEvent completed = (PaymentCompletedEvent) events.get(0);
        assertEquals("ELECTROCO", completed.billerCode());
        assertEquals("ELECTRICITY", completed.serviceCode());
        assertEquals(egp("352.50"), completed.totalAmount());
    }

    @Test
    void anAmountOutsideTheServiceRangeIsRejectedWithTheRange() {
        InvalidBillRequestException low = assertThrows(InvalidBillRequestException.class,
                () -> payElectricity("key-low", "123456", "4.99"));
        InvalidBillRequestException high = assertThrows(InvalidBillRequestException.class,
                () -> payElectricity("key-high", "123456", "10000.01"));

        assertEquals("amount", low.field());
        assertTrue(low.getMessage().contains("5.00") && low.getMessage().contains("10000.00"),
                low.getMessage());
        assertEquals("amount", high.field());
        assertTrue(payments.rows.isEmpty());
        assertTrue(wallet.holds.isEmpty());
    }

    @Test
    void aDisabledServiceCannotReceiveNewPayments() {
        assertThrows(ServiceNotAvailableException.class,
                () -> pay("key-x", RETIRED, "meterNumber", "123456", "100.00"));
        assertThrows(ServiceNotAvailableException.class,
                () -> pay("key-y", UUID.randomUUID(), "meterNumber", "123456", "100.00"));
        assertTrue(payments.rows.isEmpty());
    }

    // ---- US-11 / HC-01: idempotency ----------------------------------------------------------

    @Test
    void theSameKeyTwiceChargesOnceAndReturnsTheOriginalResult() {
        electroCo.payResults.add(BillerResult.success("EC-1"));

        PaymentView first = payElectricity("key-dup", "123456", "350.00");
        PaymentView second = payElectricity("key-dup", "123456", "350.00");

        assertEquals(first, second);
        assertEquals(1, electroCo.payCalls.get());
        assertEquals(1, wallet.holds.size());
        assertEquals(1, wallet.captures.size());
        assertEquals(1, payments.rows.size());
    }

    @Test
    void theSameKeyWithADifferentAmountIsAConflict() {
        electroCo.payResults.add(BillerResult.success("EC-1"));
        payElectricity("key-a18", "123456", "350.00");

        assertThrows(DuplicateRequestConflictException.class,
                () -> payElectricity("key-a18", "123456", "351.00"));
        assertEquals(1, payments.rows.size());
        assertEquals(1, electroCo.payCalls.get());
    }

    @Test
    void aBillAlreadyBeingPaidCannotBePaidAgain() {
        electroCo.payResults.add(BillerResult.timeout());
        payElectricity("key-1", "123456", "350.00");

        assertThrows(BillAlreadyInFlightException.class,
                () -> payElectricity("key-2", "123456", "350.00"));
        assertEquals(1, wallet.holds.size());
        assertEquals(1, electroCo.payCalls.get());
    }

    // ---- US-10 / US-14 / fraud: rejected before money moves ----------------------------------

    @Test
    void insufficientBalanceRejectsWithoutCallingTheBiller() {
        UUID poorCustomer = UUID.randomUUID();
        wallet.open(poorCustomer, "100.00");

        PaymentView rejected = service.pay(poorCustomer, "key-poor", new PayBillRequest(ELECTRICITY,
                Map.of("meterNumber", "123456"), new BigDecimal("350.00")));

        assertEquals("REJECTED", rejected.status());
        assertEquals("INSUFFICIENT_FUNDS", rejected.failureCode());
        assertEquals(0, electroCo.payCalls.get());
        assertEquals(new WalletBalance(egp("100.00"), egp("0.00")),
                wallet.getBalance(wallet.getWalletId(poorCustomer)));
        assertTrue(events.get(0) instanceof PaymentFailedEvent);
    }

    @Test
    void aFraudDenialRejectsBeforeAnyMoneyMoves() {
        fraudDecision = FraudCheckService.Decision.deny("VELOCITY", "More than 5 payments in 60 seconds");

        PaymentView rejected = payElectricity("key-fraud", "123456", "350.00");

        assertEquals("REJECTED", rejected.status());
        assertEquals("VELOCITY", rejected.failureCode());
        assertEquals("More than 5 payments in 60 seconds", rejected.failureMessage());
        assertTrue(wallet.holds.isEmpty());
        assertEquals(0, electroCo.payCalls.get());
        assertEquals(List.of("INITIATED", "REJECTED"), statuses(rejected.reference()));
    }

    @Test
    void fraudSeesTheTotalTodaysSpendAndTheRecentAttempts() {
        electroCo.payResults.add(BillerResult.success("EC-1"));
        payElectricity("key-1", "123456", "350.00");

        payElectricity("key-2", "654321", "100.00");

        FraudCheckService.Command command = fraudSaw.get();
        assertEquals(customer, command.customerId());
        assertEquals(egp("102.50"), command.amount());
        assertEquals(egp("352.50"), command.spentToday());
        assertEquals(1, command.recentPaymentCount());
        assertEquals("654321", command.accountIdentifier());
    }

    // ---- US-13 / HC-03: refusal ---------------------------------------------------------------

    @Test
    void aBillerRefusalFailsThenRefundsAndReleasesTheHold() {
        aquaCo.payResults.add(BillerResult.failed(FailureReason.AMOUNT_EXCEEDS_BILL, "205"));

        PaymentView refunded = pay("key-aq", WATER, "accountNumber", "5001", "200.00");

        assertEquals("REFUNDED", refunded.status());
        assertEquals("AMOUNT_EXCEEDS_BILL", refunded.failureCode());
        assertEquals(FailureReason.AMOUNT_EXCEEDS_BILL.message(), refunded.failureMessage());
        assertEquals(List.of("INITIATED", "FUNDS_HELD", "SENT_TO_BILLER", "FAILED", "REFUNDED"),
                statuses(refunded.reference()));
        assertEquals(new WalletBalance(egp("1000.00"), egp("0.00")), balance());
        assertTrue(wallet.captures.isEmpty());
        PaymentFailedEvent failed = (PaymentFailedEvent) events.get(0);
        assertEquals("AMOUNT_EXCEEDS_BILL", failed.failureCode());
        assertEquals("AQUACO", failed.billerCode());
    }

    // ---- US-16 / HC-02: no answer --------------------------------------------------------------

    @Test
    void aTimeoutLeavesThePaymentUnknownAndTheMoneyHeld() {
        electroCo.payResults.add(BillerResult.timeout());
        Instant before = Instant.now();

        PaymentView unknown = payElectricity("key-slow", "123456", "350.00");

        assertEquals("UNKNOWN", unknown.status());
        assertNull(unknown.failureCode());
        assertNotNull(unknown.message());
        assertTrue(unknown.message().toLowerCase().contains("processed"), unknown.message());
        assertEquals(new WalletBalance(egp("647.50"), egp("352.50")), balance());
        assertTrue(wallet.releases.isEmpty() && wallet.captures.isEmpty());
        Instant retryAt = payments.findByReference(unknown.reference()).orElseThrow().getNextRetryAt();
        assertTrue(!retryAt.isBefore(before.plusSeconds(60))
                && !retryAt.isAfter(Instant.now().plusSeconds(60)), String.valueOf(retryAt));
        assertTrue(events.isEmpty());
    }

    @Test
    void anErrorAfterTheRequestWasSentIsUnknownNotAFailure() {
        electroCo.payFailure = new IllegalStateException("connection reset after send");

        PaymentView unknown = payElectricity("key-reset", "123456", "350.00");

        assertEquals("UNKNOWN", unknown.status());
        assertTrue(wallet.releases.isEmpty());
    }

    // ---- US-17 / HC-06: TopUpNet callbacks -----------------------------------------------------

    @Test
    void anAcceptedTopUpCompletesOnceOnAConfirmedCallback() {
        topUpNet.payResults.add(BillerResult.pending("TN500001"));
        PaymentView accepted = pay("key-tn", MOBILE, "phoneNumber", "01012345678", "50.00");
        assertEquals("SENT_TO_BILLER", accepted.status());
        assertEquals("TN500001", accepted.billerReference());

        topUpNet.statusResult = BillerResult.success("TN500001");
        service.onBillerResult(accepted.reference(), BillerResult.success("TN500001"));
        service.onBillerResult(accepted.reference(), BillerResult.success("TN500001"));

        PaymentView done = service.findForCustomer(customer, accepted.reference());
        assertEquals("COMPLETED", done.status());
        assertEquals(1, wallet.captures.size());
        assertEquals(1, topUpNet.statusCalls.get(), "the duplicate is ignored without asking again");
        assertEquals(1, events.size());
        assertEquals(List.of("INITIATED", "FUNDS_HELD", "SENT_TO_BILLER", "COMPLETED"),
                statuses(accepted.reference()));
    }

    @Test
    void aCallbackTheBillerDoesNotConfirmChangesNothing() {
        topUpNet.payResults.add(BillerResult.pending("TN500002"));
        PaymentView accepted = pay("key-tn", MOBILE, "phoneNumber", "01012345678", "50.00");

        topUpNet.statusResult = BillerResult.pending("TN500002");
        service.onBillerResult(accepted.reference(), BillerResult.success("TN500002"));

        assertEquals("SENT_TO_BILLER", service.findForCustomer(customer, accepted.reference()).status());
        assertTrue(wallet.captures.isEmpty());
    }

    @Test
    void aFailedCallbackConfirmedByTheBillerReleasesTheHold() {
        topUpNet.payResults.add(BillerResult.pending("TN500003"));
        PaymentView accepted = pay("key-tn", MOBILE, "phoneNumber", "01012345678", "50.00");

        topUpNet.statusResult = BillerResult.failed(FailureReason.INVALID_ACCOUNT, "TN_INVALID_MSISDN");
        service.onBillerResult(accepted.reference(),
                BillerResult.failed(FailureReason.INVALID_ACCOUNT, "TN_INVALID_MSISDN"));

        PaymentView refunded = service.findForCustomer(customer, accepted.reference());
        assertEquals("REFUNDED", refunded.status());
        assertEquals("INVALID_ACCOUNT", refunded.failureCode());
        assertEquals(new WalletBalance(egp("1000.00"), egp("0.00")), balance());
    }

    @Test
    void aCallbackForAnotherTransactionOrAnUnknownReferenceIsIgnored() {
        topUpNet.payResults.add(BillerResult.pending("TN500004"));
        PaymentView accepted = pay("key-tn", MOBILE, "phoneNumber", "01012345678", "50.00");
        topUpNet.statusResult = BillerResult.success("TN500004");

        service.onBillerResult(accepted.reference(), BillerResult.success("TN999999"));
        service.onBillerResult("PL-DOES-NOT-EXIST", BillerResult.success("TN500004"));

        assertEquals("SENT_TO_BILLER", service.findForCustomer(customer, accepted.reference()).status());
        assertEquals(0, topUpNet.statusCalls.get());
    }

    // ---- US-15 / NFR-08: reading payments ------------------------------------------------------

    @Test
    void supportSeesTheFullHistoryAndOnlyThisPaymentsLedgerEntries() {
        electroCo.payResults.add(BillerResult.success("EC-9"));
        PaymentView paid = payElectricity("key-1", "123456", "350.00");

        PaymentDetailsView details = service.findForSupport(paid.reference());

        assertEquals(paid, details.payment());
        assertEquals(customer, details.customerId());
        assertEquals(4, details.history().size());
        assertNull(details.history().get(0).fromStatus());
        assertEquals("SENT_TO_BILLER", details.history().get(3).fromStatus());
        assertTrue(details.ledgerEntries().stream().allMatch(e -> paid.id().equals(e.paymentId())));
        assertEquals(1, details.ledgerEntries().size());
    }

    @Test
    void anUnknownReferenceIsNotFound() {
        assertThrows(PaymentNotFoundException.class, () -> service.findForSupport("PL-NOPE"));
    }

    @Test
    void aCustomerCannotReadAnotherCustomersPayment() {
        electroCo.payResults.add(BillerResult.success("EC-1"));
        PaymentView paid = payElectricity("key-1", "123456", "350.00");

        assertThrows(PaymentNotFoundException.class,
                () -> service.findForCustomer(UUID.randomUUID(), paid.reference()));
        assertEquals(paid, service.findForCustomer(customer, paid.reference()));
    }
}
