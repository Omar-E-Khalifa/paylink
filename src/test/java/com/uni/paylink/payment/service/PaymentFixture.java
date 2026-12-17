package com.uni.paylink.payment.service;

import com.uni.paylink.EventPublisher;
import com.uni.paylink.FraudCheckService;
import com.uni.paylink.Money;
import com.uni.paylink.PaymentEvent;
import com.uni.paylink.catalog.dto.BillerServiceView;
import com.uni.paylink.catalog.dto.ServiceFieldView;
import com.uni.paylink.fees.dto.FeeQuote;
import com.uni.paylink.fees.service.CommissionService;
import com.uni.paylink.fees.service.FeeService;
import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.InquiryResult;
import com.uni.paylink.integration.service.BillerAdapterRegistry;
import com.uni.paylink.payment.dto.PayBillRequest;
import com.uni.paylink.payment.dto.PaymentView;
import com.uni.paylink.payment.entity.Payment;
import com.uni.paylink.payment.service.PaymentTestDoubles.FakeCatalog;
import com.uni.paylink.payment.service.PaymentTestDoubles.FakeWallet;
import com.uni.paylink.payment.service.PaymentTestDoubles.InMemoryPayments;
import com.uni.paylink.payment.service.PaymentTestDoubles.MutableClock;
import com.uni.paylink.payment.service.PaymentTestDoubles.ScriptedBiller;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A payment service wired to in-memory doubles and a clock the test moves forward. */
final class PaymentFixture {

    static final UUID ELECTRICITY = UUID.fromString("11000000-0000-0000-0000-000000000001");
    static final UUID WATER = UUID.fromString("11000000-0000-0000-0000-000000000002");
    static final UUID MOBILE = UUID.fromString("11000000-0000-0000-0000-000000000003");

    final List<String> journal = new ArrayList<>();
    final InMemoryPayments payments = new InMemoryPayments();
    final FakeWallet wallet = new FakeWallet(journal);
    final FakeCatalog catalog = new FakeCatalog();
    final ScriptedBiller electroCo = new ScriptedBiller(BillerCode.ELECTROCO, journal);
    final ScriptedBiller aquaCo = new ScriptedBiller(BillerCode.AQUACO, journal);
    final ScriptedBiller topUpNet = new ScriptedBiller(BillerCode.TOPUPNET, journal);
    final List<PaymentEvent> events = new ArrayList<>();
    final MutableClock clock = new MutableClock();
    final UUID customer = UUID.randomUUID();
    final PaymentService service;
    final UnknownPaymentRequeryJob job;

    PaymentFixture() {
        catalog.services.put(ELECTRICITY, service(ELECTRICITY, "ELECTROCO", "ELECTRICITY",
                new ServiceFieldView("meterNumber", "Meter number", true, "^[0-9]{6,20}$")));
        catalog.services.put(WATER, service(WATER, "AQUACO", "WATER",
                new ServiceFieldView("accountNumber", "Account number", true, "^[0-9]{3,20}$")));
        catalog.services.put(MOBILE, service(MOBILE, "TOPUPNET", "MOBILE",
                new ServiceFieldView("phoneNumber", "Phone number", true, "^01[0125][0-9]{8}$")));
        electroCo.inquiry = InquiryResult.found(egp("350.00"), "EC-BILL-1");
        wallet.open(customer, "1000.00");
        EventPublisher publisher = events::add;
        FraudCheckService allowAll = command -> FraudCheckService.Decision.allow();
        service = new PaymentService(payments, catalog,
                new BillerAdapterRegistry(List.of(electroCo, aquaCo, topUpNet)), wallet, fees(),
                new CommissionService(new BigDecimal("0.40")), allowAll, publisher,
                payments.transactions(), properties(), clock);
        job = new UnknownPaymentRequeryJob(service);
    }

    static PaymentProperties properties() {
        return new PaymentProperties("Africa/Cairo",
                List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15)),
                Duration.ofMinutes(5), "test-only-agent-code-secret", Duration.ofMinutes(10));
    }

    static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }

    static FeeService fees() {
        return new FeeService(null, null, null, null, Clock.systemUTC()) {
            @Override
            public FeeQuote quote(String serviceCode, Money amount) {
                Money fee = "MOBILE".equals(serviceCode) ? egp("1.00") : egp("2.50");
                return new FeeQuote(serviceCode, amount, fee, fee.percentage(new BigDecimal("40")));
            }
        };
    }

    private static BillerServiceView service(UUID id, String billerCode, String serviceCode,
            ServiceFieldView field) {
        return new BillerServiceView(UUID.nameUUIDFromBytes(billerCode.getBytes()), billerCode,
                billerCode, id, serviceCode, serviceCode, egp("5.00"), egp("10000.00"), true, List.of(field));
    }

    PaymentView payElectricity(String key, String meter, String amount) {
        return service.pay(customer, key, new PayBillRequest(ELECTRICITY, Map.of("meterNumber", meter),
                new BigDecimal(amount)));
    }

    PaymentView topUp(String key, String phone, String amount) {
        return service.pay(customer, key, new PayBillRequest(MOBILE, Map.of("phoneNumber", phone),
                new BigDecimal(amount)));
    }

    Payment stored(String reference) {
        return payments.findByReference(reference).orElseThrow();
    }

    /** Moves the clock a little past the given minutes, so a re-query due exactly then is due. */
    void minutesPass(long minutes) {
        clock.advance(Duration.ofMinutes(minutes).plusSeconds(1));
    }
}
