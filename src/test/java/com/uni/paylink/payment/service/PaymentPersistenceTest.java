package com.uni.paylink.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.FailureReason;
import com.uni.paylink.integration.service.BillerAdapterRegistry;
import com.uni.paylink.payment.dto.AgentCodeView;
import com.uni.paylink.payment.dto.AgentPayRequest;
import com.uni.paylink.payment.dto.PayBillRequest;
import com.uni.paylink.payment.dto.PaymentDetailsView;
import com.uni.paylink.payment.dto.PaymentView;
import com.uni.paylink.payment.service.PaymentTestDoubles.ScriptedBiller;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.dto.LedgerEntryView;
import com.uni.paylink.wallet.dto.WalletBalance;
import com.uni.paylink.wallet.service.WalletService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * The payment flow on the real schema, real wallet and real fee rules: proves the JPA mapping
 * of payments and their history against V2_7, and that money and status survive a reload.
 * Only the billers are scripted.
 */
class PaymentPersistenceTest extends DatabaseTest {

    private static final UUID ELECTRICITY = UUID.fromString("11000000-0000-0000-0000-000000000001");
    private static final UUID WATER = UUID.fromString("11000000-0000-0000-0000-000000000002");

    @MockitoBean
    private BillerAdapterRegistry registry;

    @Autowired
    private PaymentService payments;

    @Autowired
    private AccountService accounts;

    @Autowired
    private WalletService wallets;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<String> journal = new ArrayList<>();
    private final ScriptedBiller electroCo = new ScriptedBiller(BillerCode.ELECTROCO, journal);
    private final ScriptedBiller aquaCo = new ScriptedBiller(BillerCode.AQUACO, journal);
    private UUID customer;
    private UUID walletId;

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
        UserView user = accounts.register(new RegisterRequest("Payment Persistence",
                "pay-" + UUID.randomUUID() + "@example.com", "+2011" + digits(8), "password123"));
        customer = user.id();
        walletId = wallets.getWalletId(customer);
        wallets.topUp(walletId, egp("1000.00"), "seed-" + UUID.randomUUID(), "Card top-up", customer);
    }

    private PaymentView pay(String key, UUID service, String field, String value, String amount) {
        return payments.pay(customer, key, new PayBillRequest(service, Map.of(field, value),
                new BigDecimal(amount)));
    }

    @Test
    void aCompletedPaymentIsStoredWithItsHistoryAndLedgerEntries() {
        electroCo.payResults.add(BillerResult.success("EC-DB-1"));

        PaymentView paid = pay("key-" + UUID.randomUUID(), ELECTRICITY, "meterNumber", digits(8), "350.00");

        assertEquals("COMPLETED", paid.status());
        assertEquals(new WalletBalance(egp("647.50"), egp("0.00")), wallets.getBalance(walletId));
        PaymentDetailsView details = payments.findForSupport(paid.reference());
        assertEquals(List.of("INITIATED", "FUNDS_HELD", "SENT_TO_BILLER", "COMPLETED"),
                details.history().stream().map(h -> h.toStatus()).toList());
        assertEquals(List.of("CAPTURE", "HOLD"),
                details.ledgerEntries().stream().map(LedgerEntryView::type).toList());
        assertEquals("EC-DB-1", details.payment().billerReference());
        assertEquals(egp("352.50"), details.payment().totalAmount());
    }

    @Test
    void theSameKeyTwiceIsOneRowOneHoldAndTheSameAnswer() {
        electroCo.payResults.add(BillerResult.success("EC-DB-2"));
        String key = "key-" + UUID.randomUUID();
        String meter = digits(9);

        PaymentView first = pay(key, ELECTRICITY, "meterNumber", meter, "100.00");
        PaymentView second = pay(key, ELECTRICITY, "meterNumber", meter, "100.00");

        assertEquals(first, second);
        assertEquals(1, electroCo.payCalls.get());
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM payments WHERE customer_id = ?", Integer.class, customer));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM ledger_entries"
                + " WHERE payment_id = ? AND entry_type = 'HOLD'", Integer.class, first.id()));
    }

    @Test
    void aRefusalIsStoredAsRefundedAndTheMoneyIsBack() {
        aquaCo.payResults.add(BillerResult.failed(FailureReason.AMOUNT_EXCEEDS_BILL, "205"));

        PaymentView refunded = pay("key-" + UUID.randomUUID(), WATER, "accountNumber", digits(6), "200.00");

        assertEquals("REFUNDED", refunded.status());
        assertEquals("AMOUNT_EXCEEDS_BILL", jdbc.queryForObject(
                "SELECT failure_code FROM payments WHERE id = ?", String.class, refunded.id()));
        assertEquals(new WalletBalance(egp("1000.00"), egp("0.00")), wallets.getBalance(walletId));
    }

    @Test
    void anUnknownPaymentKeepsItsHoldAndItsRetryTime() {
        electroCo.payResults.add(BillerResult.timeout());

        PaymentView unknown = pay("key-" + UUID.randomUUID(), ELECTRICITY, "meterNumber", digits(10), "50.00");

        assertEquals("UNKNOWN", unknown.status());
        assertNotNull(jdbc.queryForObject(
                "SELECT next_retry_at FROM payments WHERE id = ?", Object.class, unknown.id()));
        assertEquals(new WalletBalance(egp("947.50"), egp("52.50")), wallets.getBalance(walletId));
        assertTrue(payments.findForSupport(unknown.reference()).history().size() == 4);
    }

    @Test
    void insufficientFundsLeavesARejectedRowAndNoHold() {
        // Above the customer's 1,000 EGP balance but below the 5,000 EGP BASIC daily limit, so the
        // wallet rejects it for insufficient funds instead of the fraud chain hitting the limit.
        PaymentView rejected = pay("key-" + UUID.randomUUID(), ELECTRICITY, "meterNumber", digits(7), "2000.00");

        assertEquals("REJECTED", rejected.status());
        assertEquals("INSUFFICIENT_FUNDS", rejected.failureCode());
        assertEquals(0, electroCo.payCalls.get());
        assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM ledger_entries WHERE payment_id = ?", Integer.class, rejected.id()));
    }

    @Test
    void anAgentPaymentCreditsTheCommissionToTheAgentsWallet() {
        electroCo.payResults.add(BillerResult.success("EC-DB-AG"));
        UserView agent = accounts.createAccount(new RegisterRequest("Persistence Agent",
                "agent-" + UUID.randomUUID() + "@example.com", "+2012" + digits(8), "password123"),
                UserType.AGENT, WalletService.SYSTEM_ACTOR_ID);
        String meter = digits(11);
        AgentCodeView code = payments.issueAgentCode(customer, new PayBillRequest(ELECTRICITY,
                Map.of("meterNumber", meter), new BigDecimal("350.00")));

        PaymentView paid = payments.payAsAgent(agent.id(), new AgentPayRequest(customer, ELECTRICITY,
                Map.of("meterNumber", meter), new BigDecimal("350.00"), code.code()));

        assertEquals("COMPLETED", paid.status());
        assertEquals(new WalletBalance(egp("647.50"), egp("0.00")), wallets.getBalance(walletId));
        assertEquals(egp("1.00"), wallets.getAvailableBalance(wallets.getWalletId(agent.id())));
        assertEquals(agent.id(), jdbc.queryForObject(
                "SELECT agent_id FROM payments WHERE id = ?", UUID.class, paid.id()));
    }

    @Test
    void theRequeryStoresEachAttemptAndCompletesOnAConfirmation() {
        electroCo.payResults.add(BillerResult.timeout());
        PaymentView unknown = pay("key-" + UUID.randomUUID(), ELECTRICITY, "meterNumber", digits(12), "50.00");

        electroCo.statusResult = BillerResult.pending(null);
        new RequeryUnknownPayment(payments, unknown.reference()).execute();
        assertEquals(1, jdbc.queryForObject(
                "SELECT retry_count FROM payments WHERE id = ?", Integer.class, unknown.id()));

        electroCo.statusResult = BillerResult.success("EC-DB-LATE");
        new RequeryUnknownPayment(payments, unknown.reference()).execute();

        assertEquals("COMPLETED", payments.findForCustomer(customer, unknown.reference()).status());
        assertEquals(new WalletBalance(egp("947.50"), egp("0.00")), wallets.getBalance(walletId));
        assertEquals("RETRY", jdbc.queryForObject("SELECT source FROM payment_status_history"
                + " WHERE payment_id = ? AND to_status = 'COMPLETED'", String.class, unknown.id()));
    }
}
