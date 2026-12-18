package com.uni.paylink.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uni.paylink.EventPublisher;
import com.uni.paylink.Money;
import com.uni.paylink.PaymentFailedEvent;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.FailureReason;
import com.uni.paylink.integration.service.BillerAdapterRegistry;
import com.uni.paylink.payment.dto.PayBillRequest;
import com.uni.paylink.payment.dto.PaymentView;
import com.uni.paylink.payment.service.PaymentTestDoubles.ScriptedBiller;
import com.uni.paylink.security.JwtService;
import com.uni.paylink.security.UserRole;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.dto.WalletBalance;
import com.uni.paylink.wallet.service.WalletService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Hard cases 1, 2, 3 and 6 and the resilience NFR (brief 2.7, docs/tests/hard-cases.md), through
 * the HTTP API with a real token, on the real schema, wallet, fee rules and fraud chain. Only the
 * billers are scripted; how each biller's wire answer becomes a result (a 12 s ElectroCo answer is
 * a TIMEOUT, AquaCo 205 is AMOUNT_EXCEEDS_BILL) is proved by the adapter tests in
 * {@code integration/service}.
 */
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class HardCasesTest extends DatabaseTest {

    private static final UUID ELECTRICITY = UUID.fromString("11000000-0000-0000-0000-000000000001");
    private static final UUID WATER = UUID.fromString("11000000-0000-0000-0000-000000000002");
    private static final UUID MOBILE = UUID.fromString("11000000-0000-0000-0000-000000000003");
    private static final String CALLBACK = "/api/integration/callbacks/topupnet";

    @MockitoBean
    private BillerAdapterRegistry registry;

    @MockitoBean
    private EventPublisher events;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtService jwt;

    @Autowired
    private AccountService accounts;

    @Autowired
    private WalletService wallets;

    @Autowired
    private PaymentService payments;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<String> journal = new ArrayList<>();
    private final ScriptedBiller electroCo = new ScriptedBiller(BillerCode.ELECTROCO, journal);
    private final ScriptedBiller aquaCo = new ScriptedBiller(BillerCode.AQUACO, journal);
    private final ScriptedBiller topUpNet = new ScriptedBiller(BillerCode.TOPUPNET, journal);
    private UUID customer;
    private UUID walletId;
    private String token;

    private static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }

    private static String digits(int length) {
        StringBuilder digits = new StringBuilder();
        while (digits.length() < length) {
            digits.append(ThreadLocalRandom.current().nextInt(10));
        }
        return digits.toString();
    }

    @BeforeEach
    void customerWith1000() {
        when(registry.get(BillerCode.ELECTROCO)).thenReturn(electroCo);
        when(registry.get(BillerCode.AQUACO)).thenReturn(aquaCo);
        when(registry.get(BillerCode.TOPUPNET)).thenReturn(topUpNet);
        UserView user = accounts.register(new RegisterRequest("Hard Case Customer",
                "hc-" + UUID.randomUUID() + "@example.com", "+2010" + digits(8), "password123"));
        customer = user.id();
        walletId = wallets.getWalletId(customer);
        wallets.topUp(walletId, egp("1000.00"), "seed-" + UUID.randomUUID(), "Card top-up", customer);
        token = jwt.generateToken(customer, UserRole.CUSTOMER);
    }

    private ResultActions pay(String key, UUID service, String field, String value, String amount) throws Exception {
        String body = "{\"serviceId\":\"" + service + "\",\"fields\":{\"" + field + "\":\"" + value + "\"},"
                + "\"amount\":" + amount + "}";
        return mvc.perform(post("/api/payments")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String referenceOf(ResultActions result) throws Exception {
        return referenceIn(result.andReturn().getResponse().getContentAsString());
    }

    private static String referenceIn(String json) {
        int start = json.indexOf("\"reference\":\"") + 13;
        return json.substring(start, json.indexOf('"', start));
    }

    private int ledgerEntries(String reference, String type) {
        return jdbc.queryForObject("SELECT count(*) FROM ledger_entries l JOIN payments p ON p.id = l.payment_id"
                + " WHERE p.reference = ? AND l.entry_type = ?", Integer.class, reference, type);
    }

    /** In transition order, as support sees it (US-15). */
    private List<String> history(String reference) {
        return payments.findForSupport(reference).history().stream().map(change -> change.toStatus()).toList();
    }

    // ---- HC-01 -----------------------------------------------------------------------------

    @Test
    void hc01SameIdempotencyKeyTwiceIsOneChargeAndTheSameAnswer() throws Exception {
        electroCo.payResults.add(BillerResult.success("EC-HC1"));
        String key = "hc01-" + UUID.randomUUID();
        String meter = digits(8);

        String first = pay(key, ELECTRICITY, "meterNumber", meter, "350.00")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String second = pay(key, ELECTRICITY, "meterNumber", meter, "350.00")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertEquals(first, second);
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM payments WHERE customer_id = ?",
                Integer.class, customer));
        String reference = referenceIn(first);
        assertEquals(1, ledgerEntries(reference, "HOLD"));
        assertEquals(1, ledgerEntries(reference, "CAPTURE"));
        assertEquals(1, electroCo.payCalls.get());
        assertEquals(new WalletBalance(egp("647.50"), egp("0.00")), wallets.getBalance(walletId));
    }

    @Test
    void hc01TheSameKeyFromTwoThreadsAtOnceIsStillOneCharge() throws Exception {
        electroCo.payResults.add(BillerResult.success("EC-HC1B"));
        String key = "hc01b-" + UUID.randomUUID();
        PayBillRequest request = new PayBillRequest(ELECTRICITY, Map.of("meterNumber", digits(9)),
                new BigDecimal("100.00"));
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            List<Future<PaymentView>> answers = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                answers.add(threads.submit(() -> {
                    start.await();
                    return payments.pay(customer, key, request);
                }));
            }
            start.countDown();
            PaymentView a = answers.get(0).get(20, TimeUnit.SECONDS);
            PaymentView b = answers.get(1).get(20, TimeUnit.SECONDS);

            assertEquals(a.id(), b.id(), "both callers get the same payment");
            assertEquals(1, ledgerEntries(a.reference(), "HOLD"));
            assertEquals(1, electroCo.payCalls.get());
        } finally {
            threads.shutdownNow();
        }
    }

    // ---- HC-02 -----------------------------------------------------------------------------

    @Test
    void hc02SlowElectroCoLeavesThePaymentUnknownWithTheMoneyHeldUntilTheRequeryConfirmsIt() throws Exception {
        electroCo.payResults.add(BillerResult.timeout());

        ResultActions answer = pay("hc02-" + UUID.randomUUID(), ELECTRICITY, "meterNumber", digits(10), "350.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNKNOWN"));
        String reference = referenceOf(answer);
        String message = answer.andReturn().getResponse().getContentAsString();

        assertTrue(message.contains("being processed"), "the customer is told: " + message);
        assertEquals(new WalletBalance(egp("647.50"), egp("352.50")), wallets.getBalance(walletId));
        assertEquals(0, ledgerEntries(reference, "RELEASE"), "nothing is refunded on a guess");

        electroCo.statusResult = BillerResult.success("EC-HC2");
        new RequeryUnknownPayment(payments, reference).execute();

        mvc.perform(get("/api/payments/" + reference).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(new WalletBalance(egp("647.50"), egp("0.00")), wallets.getBalance(walletId));
        assertEquals(List.of("INITIATED", "FUNDS_HELD", "SENT_TO_BILLER", "UNKNOWN", "COMPLETED"),
                history(reference));
    }

    // ---- HC-03 -----------------------------------------------------------------------------

    @Test
    void hc03AquaCoRefusalFailsThenRefundsAndAnnouncesTheReason() throws Exception {
        aquaCo.payResults.add(BillerResult.failed(FailureReason.AMOUNT_EXCEEDS_BILL, "205"));

        String reference = referenceOf(pay("hc03-" + UUID.randomUUID(), WATER, "accountNumber", digits(6), "300.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.failureCode").value("AMOUNT_EXCEEDS_BILL")));

        assertEquals("AMOUNT_EXCEEDS_BILL", jdbc.queryForObject(
                "SELECT failure_code FROM payments WHERE reference = ?", String.class, reference));
        assertEquals(List.of("INITIATED", "FUNDS_HELD", "SENT_TO_BILLER", "FAILED", "REFUNDED"), history(reference));
        assertEquals(1, ledgerEntries(reference, "RELEASE"));
        assertEquals(new WalletBalance(egp("1000.00"), egp("0.00")), wallets.getBalance(walletId));
        // The SMS itself is sent by Notifications from this event (HC-05 tests its delivery).
        verify(events).publish(argThat(event -> event instanceof PaymentFailedEvent failed
                && reference.equals(failed.reference())
                && "AMOUNT_EXCEEDS_BILL".equals(failed.failureCode())
                && FailureReason.AMOUNT_EXCEEDS_BILL.message().equals(failed.failureMessage())));
    }

    // ---- HC-06 -----------------------------------------------------------------------------

    @Test
    void hc06DuplicateTopUpNetSuccessCallbackCompletesOnceAndTheSecondIsLogged(CapturedOutput output)
            throws Exception {
        topUpNet.payResults.add(BillerResult.pending("TN-HC6"));
        String reference = referenceOf(pay("hc06-" + UUID.randomUUID(), MOBILE, "phoneNumber",
                "010" + digits(8), "50.00").andExpect(jsonPath("$.status").value("SENT_TO_BILLER")));
        topUpNet.statusResult = BillerResult.success("TN-HC6");
        String callback = "{\"clientRef\":\"" + reference + "\",\"txnId\":\"TN-HC6\",\"status\":\"SUCCESS\","
                + "\"errorCode\":null}";

        mvc.perform(post(CALLBACK).contentType(MediaType.APPLICATION_JSON).content(callback))
                .andExpect(status().isOk());
        mvc.perform(post(CALLBACK).contentType(MediaType.APPLICATION_JSON).content(callback))
                .andExpect(status().isOk());

        assertEquals("COMPLETED", jdbc.queryForObject(
                "SELECT status FROM payments WHERE reference = ?", String.class, reference));
        assertEquals(1, ledgerEntries(reference, "CAPTURE"));
        assertEquals(1, history(reference).stream().filter("COMPLETED"::equals).count());
        assertEquals(1, topUpNet.statusCalls.get(), "the duplicate is dropped before asking TopUpNet again");
        assertTrue(output.getAll().contains("Duplicate or late callback for " + reference + " ignored"),
                "the second callback is logged");
    }

    // ---- Resilience NFR --------------------------------------------------------------------

    @Test
    void resilienceAHangingBillerDoesNotBlockPaymentsToTheOthers() throws Exception {
        aquaCo.payDelayMs = 3_000;
        aquaCo.payResults.add(BillerResult.timeout());
        electroCo.payResults.add(BillerResult.success("EC-RES"));
        topUpNet.payResults.add(BillerResult.pending("TN-RES"));

        CompletableFuture<PaymentView> stuck = CompletableFuture.supplyAsync(() -> payments.pay(customer,
                "res-aqua-" + UUID.randomUUID(), new PayBillRequest(WATER, Map.of("accountNumber", digits(6)),
                        new BigDecimal("100.00"))));
        Thread.sleep(200);

        long started = System.nanoTime();
        pay("res-ec-" + UUID.randomUUID(), ELECTRICITY, "meterNumber", digits(8), "100.00")
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        pay("res-tn-" + UUID.randomUUID(), MOBILE, "phoneNumber", "011" + digits(8), "20.00")
                .andExpect(jsonPath("$.status").value("SENT_TO_BILLER"));
        long tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        assertTrue(tookMs < 2_000, "ElectroCo and TopUpNet waited " + tookMs + " ms for AquaCo");
        assertTrue(!stuck.isDone(), "AquaCo was still hanging while the others were paid");
        assertEquals("UNKNOWN", stuck.get(10, TimeUnit.SECONDS).status());
    }

    @Test
    void resilienceABillerThatIsDownRefundsItsOwnPaymentsOnly() throws Exception {
        aquaCo.payResults.add(BillerResult.failed(FailureReason.BILLER_UNAVAILABLE, "HTTP_503"));
        electroCo.payResults.add(BillerResult.success("EC-RES2"));

        pay("down-aqua-" + UUID.randomUUID(), WATER, "accountNumber", digits(6), "100.00")
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.failureCode").value("BILLER_UNAVAILABLE"));
        pay("down-ec-" + UUID.randomUUID(), ELECTRICITY, "meterNumber", digits(8), "100.00")
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        assertEquals(new WalletBalance(egp("897.50"), egp("0.00")), wallets.getBalance(walletId));
    }
}
