package com.uni.paylink.payment.service;

import static com.uni.paylink.payment.service.PaymentFixture.ELECTRICITY;
import static com.uni.paylink.payment.service.PaymentFixture.egp;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.payment.dto.AgentCodeView;
import com.uni.paylink.payment.dto.AgentPayRequest;
import com.uni.paylink.payment.dto.PayBillRequest;
import com.uni.paylink.payment.dto.PaymentView;
import com.uni.paylink.payment.exception.AgentTemporarilyLockedException;
import com.uni.paylink.payment.exception.InvalidConfirmationCodeException;
import com.uni.paylink.payment.exception.PaymentNotFoundException;
import com.uni.paylink.wallet.dto.CaptureSettlement;
import com.uni.paylink.wallet.dto.WalletBalance;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Agent payments (FR-17, US-20, A-08): the money comes from the customer's wallet, only with the
 * confirmation code the customer generated for that bill and amount, and 40% of the fee goes to
 * the agent when the payment completes.
 */
class AgentPaymentTest {

    private static final String METER = "123456";

    private final PaymentFixture f = new PaymentFixture();
    private final UUID agent = UUID.randomUUID();

    private AgentCodeView customerCode(String meter, String amount) {
        return f.service.issueAgentCode(f.customer, new PayBillRequest(ELECTRICITY,
                Map.of("meterNumber", meter), new BigDecimal(amount)));
    }

    private PaymentView agentPays(UUID customer, String meter, String amount, String code) {
        return f.service.payAsAgent(agent, new AgentPayRequest(customer, ELECTRICITY,
                Map.of("meterNumber", meter), new BigDecimal(amount), code));
    }

    private WalletBalance customerBalance() {
        return f.wallet.getBalance(f.wallet.getWalletId(f.customer));
    }

    private static String otherThan(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    @Test
    void anAgentPaysFromTheCustomersWalletWithTheCustomersCodeAndEarnsTheCommission() {
        f.electroCo.payResults.add(BillerResult.success("EC-AG-1"));
        AgentCodeView code = customerCode(METER, "350.00");
        assertTrue(code.code().matches("[0-9]{6}"), code.code());

        PaymentView paid = agentPays(f.customer, METER, "350.00", code.code());

        assertEquals("COMPLETED", paid.status());
        assertEquals(new WalletBalance(egp("647.50"), egp("0.00")), customerBalance());
        CaptureSettlement settlement = f.wallet.captures.get(paid.id());
        assertEquals(egp("2.50"), settlement.fee());
        assertEquals(egp("1.00"), settlement.agentCommission());
        assertEquals(agent, settlement.agentId());
        assertEquals(agent, ((PaymentCompletedEvent) f.events.get(0)).agentId());
        assertEquals(agent, f.stored(paid.reference()).getAgentId());
    }

    @Test
    void aWrongCodeIsRejectedAndNothingIsHeld() {
        AgentCodeView code = customerCode(METER, "350.00");

        assertThrows(InvalidConfirmationCodeException.class,
                () -> agentPays(f.customer, METER, "350.00", otherThan(code.code())));

        assertTrue(f.payments.rows.isEmpty(), "no payment row on someone's account without their code");
        assertTrue(f.wallet.holds.isEmpty());
        assertEquals(0, f.electroCo.payCalls.get());
    }

    @Test
    void aCodeOnlyConfirmsTheBillAndAmountItWasMadeFor() {
        AgentCodeView code = customerCode(METER, "350.00");

        assertThrows(InvalidConfirmationCodeException.class,
                () -> agentPays(f.customer, METER, "351.00", code.code()));
        assertThrows(InvalidConfirmationCodeException.class,
                () -> agentPays(f.customer, "654321", "350.00", code.code()));
        assertThrows(InvalidConfirmationCodeException.class,
                () -> agentPays(UUID.randomUUID(), METER, "350.00", code.code()));
        assertTrue(f.wallet.holds.isEmpty());
    }

    @Test
    void theSameCodeSentTwiceIsOnePayment() {
        f.electroCo.payResults.add(BillerResult.success("EC-AG-2"));
        AgentCodeView code = customerCode(METER, "350.00");

        PaymentView first = agentPays(f.customer, METER, "350.00", code.code());
        PaymentView again = agentPays(f.customer, METER, "350.00", code.code());

        assertEquals(first, again);
        assertEquals(1, f.wallet.holds.size());
        assertEquals(1, f.electroCo.payCalls.get());
    }

    @Test
    void aCodeExpires() {
        AgentCodeView code = customerCode(METER, "350.00");
        assertTrue(code.expiresAt().isAfter(f.clock.instant().plus(Duration.ofMinutes(9))));

        f.clock.advance(Duration.between(f.clock.instant(), code.expiresAt()).plusSeconds(1));

        assertThrows(InvalidConfirmationCodeException.class,
                () -> agentPays(f.customer, METER, "350.00", code.code()));
    }

    @Test
    void fiveWrongCodesLockTheAgentForTenMinutes() {
        f.electroCo.payResults.add(BillerResult.success("EC-AG-3"));
        AgentCodeView code = customerCode(METER, "350.00");
        for (int i = 0; i < 5; i++) {
            assertThrows(InvalidConfirmationCodeException.class,
                    () -> agentPays(f.customer, METER, "350.00", otherThan(code.code())));
        }

        assertThrows(AgentTemporarilyLockedException.class,
                () -> agentPays(f.customer, METER, "350.00", code.code()));

        f.clock.advance(Duration.ofMinutes(10).plusSeconds(1));
        AgentCodeView fresh = customerCode(METER, "350.00");
        assertEquals("COMPLETED", agentPays(f.customer, METER, "350.00", fresh.code()).status());
    }

    @Test
    void codesDifferPerCustomerAndPerBill() {
        UUID otherCustomer = UUID.randomUUID();
        f.wallet.open(otherCustomer, "10.00");

        AgentCodeView mine = customerCode(METER, "350.00");
        AgentCodeView theirs = f.service.issueAgentCode(otherCustomer, new PayBillRequest(ELECTRICITY,
                Map.of("meterNumber", METER), new BigDecimal("350.00")));
        AgentCodeView otherBill = customerCode("654321", "350.00");

        assertNotEquals(mine.code(), theirs.code());
        assertNotEquals(mine.code(), otherBill.code());
    }

    @Test
    void anAgentReadsOnlyThePaymentsTheyMade() {
        f.electroCo.payResults.add(BillerResult.success("EC-AG-4"));
        PaymentView paid = agentPays(f.customer, METER, "350.00", customerCode(METER, "350.00").code());

        assertEquals(paid, f.service.findForAgent(agent, paid.reference()));
        assertThrows(PaymentNotFoundException.class,
                () -> f.service.findForAgent(UUID.randomUUID(), paid.reference()));
    }
}
