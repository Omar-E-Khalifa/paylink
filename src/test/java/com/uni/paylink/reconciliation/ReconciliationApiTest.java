package com.uni.paylink.reconciliation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.BillerPaymentRequest;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.FailureReason;
import com.uni.paylink.integration.dto.InquiryRequest;
import com.uni.paylink.integration.dto.InquiryResult;
import com.uni.paylink.integration.service.BillerAdapter;
import com.uni.paylink.integration.service.BillerAdapterRegistry;
import com.uni.paylink.payment.dto.PayBillRequest;
import com.uni.paylink.payment.dto.PaymentDetailsView;
import com.uni.paylink.payment.dto.PaymentView;
import com.uni.paylink.payment.service.PaymentService;
import com.uni.paylink.platform.dto.AuditEntryView;
import com.uni.paylink.platform.service.AuditService;
import com.uni.paylink.security.JwtService;
import com.uni.paylink.security.UserRole;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.dto.WalletBalance;
import com.uni.paylink.wallet.service.WalletService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * US-25 / FR-26 / HC-07: reconciliation compares the biller's settlement CSV with PayLink's
 * payments, flags differences for support, and resolves Unknown payments from the file.
 */
@AutoConfigureMockMvc
class ReconciliationApiTest extends DatabaseTest {

    private static final UUID ELECTRICITY = UUID.fromString("11000000-0000-0000-0000-000000000001");
    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AccountService accounts;

    @Autowired
    private JwtService jwt;

    @Autowired
    private PaymentService payments;

    @Autowired
    private WalletService wallets;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AuditService audit;

    @MockitoBean
    private BillerAdapterRegistry registry;

    private final StubBiller electroCo = new StubBiller(BillerCode.ELECTROCO);
    private UUID customer;
    private UUID walletId;
    private UserView admin;
    private String adminToken;
    private String customerToken;

    @BeforeEach
    void setUp() {
        when(registry.get(BillerCode.ELECTROCO)).thenReturn(electroCo);
        electroCo.payResult = BillerResult.success("EC-STUB");
        admin = accounts.createAccount(request("Reconciliation Admin"), UserType.ADMIN,
                WalletService.SYSTEM_ACTOR_ID);
        adminToken = jwt.generateToken(admin.id(), UserRole.ADMIN);
        UserView user = accounts.register(request("Reconciliation Customer"));
        customer = user.id();
        customerToken = jwt.generateToken(customer, UserRole.CUSTOMER);
        walletId = wallets.getWalletId(customer);
        wallets.topUp(walletId, egp("1000.00"), "topup-" + UUID.randomUUID(), "Test top-up", customer);
    }

    @Test
    void settlementListingAFailedPaymentFlagsADifferenceAndLeavesItUnchanged() throws Exception {
        electroCo.payResult = BillerResult.failed(FailureReason.BILLER_REFUSED, "REFUSED");
        String meter = digits(9);
        PaymentView failed = pay("50.00", meter);
        assertEquals("REFUNDED", failed.status());

        String settlement = csv(line(failed.reference(), "EC-FAIL-1", meter, "50.00"));
        MvcResult result = run("ELECTROCO", settlement)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.billerCode").value("ELECTROCO"))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.settlementRecords").value(1))
                .andExpect(jsonPath("$.discrepancies").value(1))
                .andExpect(jsonPath("$.diffs[0].paymentReference").value(failed.reference()))
                .andExpect(jsonPath("$.diffs[0].paymentStatus").value("REFUNDED"))
                .andExpect(jsonPath("$.diffs[0].type").value("SETTLED_BUT_FAILED"))
                .andReturn();
        String runId = JsonPath.read(result.getResponse().getContentAsString(), "$.id");

        mvc.perform(get("/api/admin/reconciliation/runs/" + runId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(runId))
                .andExpect(jsonPath("$.diffs[0].type").value("SETTLED_BUT_FAILED"));

        assertEquals("REFUNDED", payments.findForSupport(failed.reference()).payment().status());
        assertEquals(new WalletBalance(egp("1000.00"), egp("0.00")), wallets.getBalance(walletId));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM reconciliation_diffs WHERE run_id = ?", Integer.class,
                UUID.fromString(runId)));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM settlement_records WHERE run_id = ?", Integer.class,
                UUID.fromString(runId)));
        List<AuditEntryView> trail = audit.history("RECONCILIATION_RUN", runId);
        assertTrue(trail.stream().anyMatch(entry -> "RECONCILIATION_RUN".equals(entry.action())
                && admin.id().equals(entry.actorId())));
    }

    @Test
    void settlementListingAnUnknownPaymentAsReceivedCompletesItAndCapturesTheHold() throws Exception {
        String meter = digits(9);
        PaymentView unknown = unknown("50.00", meter);
        assertEquals("UNKNOWN", unknown.status());

        run("ELECTROCO", csv(line(unknown.reference(), "EC-SETTLE-1", meter, "50.00")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.settlementRecords").value(1))
                .andExpect(jsonPath("$.matched").value(1))
                .andExpect(jsonPath("$.capturedUnknown").value(1))
                .andExpect(jsonPath("$.discrepancies").value(0));

        PaymentDetailsView resolved = payments.findForSupport(unknown.reference());
        assertEquals("COMPLETED", resolved.payment().status());
        assertEquals("EC-SETTLE-1", resolved.payment().billerReference());
        assertEquals(new WalletBalance(egp("947.50"), egp("0.00")), wallets.getBalance(walletId));
        assertTrue(resolved.history().stream().anyMatch(change ->
                "UNKNOWN".equals(change.fromStatus()) && "COMPLETED".equals(change.toStatus())
                        && "RECONCILIATION".equals(change.source())));
        assertEquals(1, resolved.ledgerEntries().stream()
                .filter(entry -> "CAPTURE".equals(entry.type())).count());
    }

    @Test
    void unknownPaymentMissingFromTheSettlementFileIsFailedAndRefunded() throws Exception {
        String meter = digits(9);
        PaymentView unknown = unknown("50.00", meter);
        assertEquals("UNKNOWN", unknown.status());
        assertEquals(new WalletBalance(egp("947.50"), egp("52.50")), wallets.getBalance(walletId));

        MvcResult result = run("ELECTROCO", csv())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.settlementRecords").value(0))
                .andExpect(jsonPath("$.matched").value(0))
                .andExpect(jsonPath("$.discrepancies").value(0))
                .andReturn();
        int refunded = JsonPath.read(result.getResponse().getContentAsString(), "$.refundedUnknown");
        assertTrue(refunded >= 1);

        PaymentDetailsView resolved = payments.findForSupport(unknown.reference());
        assertEquals("REFUNDED", resolved.payment().status());
        assertEquals("SETTLEMENT_NOT_RECEIVED", resolved.payment().failureCode());
        assertEquals(new WalletBalance(egp("1000.00"), egp("0.00")), wallets.getBalance(walletId));
        assertTrue(resolved.history().stream().anyMatch(change ->
                "UNKNOWN".equals(change.fromStatus()) && "FAILED".equals(change.toStatus())
                        && "RECONCILIATION".equals(change.source())));
        assertTrue(resolved.ledgerEntries().stream().anyMatch(entry -> "RELEASE".equals(entry.type())));
    }

    @Test
    void settlementLineWithADifferentAmountLeavesTheUnknownPaymentHeld() throws Exception {
        String meter = digits(9);
        PaymentView unknown = unknown("50.00", meter);

        run("ELECTROCO", csv(line(unknown.reference(), "EC-WRONG-AMOUNT", meter, "60.00")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.matched").value(0))
                .andExpect(jsonPath("$.discrepancies").value(1))
                .andExpect(jsonPath("$.diffs[0].type").value("AMOUNT_MISMATCH"))
                .andExpect(jsonPath("$.diffs[0].paymentReference").value(unknown.reference()))
                .andExpect(jsonPath("$.diffs[0].paymentStatus").value("UNKNOWN"));

        assertEquals("UNKNOWN", payments.findForSupport(unknown.reference()).payment().status());
        assertEquals(new WalletBalance(egp("947.50"), egp("52.50")), wallets.getBalance(walletId));
    }

    @Test
    void settlementLineForAReferencePayLinkDoesNotKnowIsADiscrepancy() throws Exception {
        String missing = "PL-DOES-NOT-EXIST";
        run("ELECTROCO", csv(line(missing, "EC-NO-PAYMENT", "12345678", "25.00")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.settlementRecords").value(1))
                .andExpect(jsonPath("$.matched").value(0))
                .andExpect(jsonPath("$.discrepancies").value(1))
                .andExpect(jsonPath("$.diffs[0].type").value("PAYMENT_NOT_FOUND"))
                .andExpect(jsonPath("$.diffs[0].paymentReference").value(missing));
    }

    @Test
    void runningTheSameSettlementFileTwiceNeverCapturesTwice() throws Exception {
        String meter = digits(9);
        PaymentView unknown = unknown("50.00", meter);
        String settlement = csv(line(unknown.reference(), "EC-TWICE", meter, "50.00"));

        run("ELECTROCO", settlement)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.capturedUnknown").value(1));
        run("ELECTROCO", settlement)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.capturedUnknown").value(0))
                .andExpect(jsonPath("$.matched").value(1))
                .andExpect(jsonPath("$.discrepancies").value(0));

        PaymentDetailsView resolved = payments.findForSupport(unknown.reference());
        assertEquals("COMPLETED", resolved.payment().status());
        assertEquals(1, resolved.ledgerEntries().stream()
                .filter(entry -> "CAPTURE".equals(entry.type())).count());
        assertEquals(new WalletBalance(egp("947.50"), egp("0.00")), wallets.getBalance(walletId));
    }

    @Test
    void onlyAnAdminCanRunReconciliationAndBadInputIsRejected() throws Exception {
        mvc.perform(post("/api/admin/reconciliation/runs")
                        .queryParam("billerCode", "ELECTROCO")
                        .contentType(CSV)
                        .content(csv()))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/admin/reconciliation/runs")
                        .queryParam("billerCode", "ELECTROCO")
                        .contentType(CSV)
                        .content(csv())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        run("ELECTROCO", "reference,amount\nPL-1,50.00\n")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_settlement_file"));

        run("ELECTROCO", csv("PL-1,EC-1,12345678,not-a-number,2026-12-17T00:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_settlement_file"));

        mvc.perform(get("/api/admin/reconciliation/runs/" + UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("reconciliation_run_not_found"));
    }

    private org.springframework.test.web.servlet.ResultActions run(String billerCode, String csv)
            throws Exception {
        return mvc.perform(post("/api/admin/reconciliation/runs")
                .queryParam("billerCode", billerCode)
                .contentType(CSV)
                .content(csv)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken));
    }

    private PaymentView unknown(String amount, String meter) {
        electroCo.payResult = BillerResult.timeout();
        return pay(amount, meter);
    }

    private PaymentView pay(String amount, String meter) {
        return payments.pay(customer, "key-" + UUID.randomUUID(),
                new PayBillRequest(ELECTRICITY, Map.of("meterNumber", meter), new BigDecimal(amount)));
    }

    private static String csv(String... lines) {
        return "reference,biller_reference,account,amount,paid_at\n"
                + (lines.length == 0 ? "" : String.join("\n", lines) + "\n");
    }

    private static String line(String reference, String billerReference, String account, String amount) {
        return reference + "," + billerReference + "," + account + "," + amount + ","
                + Instant.now();
    }

    private static RegisterRequest request(String name) {
        return new RegisterRequest(name, name.toLowerCase().replace(' ', '.') + "-"
                + UUID.randomUUID() + "@example.com",
                "+2010" + digits(8), "password123");
    }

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

    private static final class StubBiller implements BillerAdapter {

        private final BillerCode code;
        private volatile BillerResult payResult = BillerResult.success("EC-STUB");

        private StubBiller(BillerCode code) {
            this.code = code;
        }

        @Override
        public BillerCode code() {
            return code;
        }

        @Override
        public InquiryResult inquire(InquiryRequest request) {
            throw new UnsupportedOperationException("Inquiry is not used by these tests");
        }

        @Override
        public BillerResult pay(BillerPaymentRequest request) {
            return payResult;
        }

        @Override
        public BillerResult queryStatus(String paymentReference) {
            return BillerResult.pending(null);
        }
    }
}
