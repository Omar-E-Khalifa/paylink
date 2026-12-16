package com.uni.paylink.fraud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.FraudCheckService;
import com.uni.paylink.FraudCheckService.Command;
import com.uni.paylink.FraudCheckService.Decision;
import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.service.WalletService;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * FR-18, FR-19 and US-24/US-31: the fraud chain rejects before any money moves, uses the
 * configured daily limit of the customer's verification level, and blocks a rapid-fire account
 * for ten minutes.
 */
class FraudServiceTest extends DatabaseTest {

    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    @Autowired
    private FraudCheckService fraud;

    @Autowired
    private AccountService accounts;

    @Test
    void aPaymentWithinTheBasicDailyLimitIsAllowed() {
        UserView customer = customer();

        Decision decision = fraud.check(command(customer, "352.50", "0.00", 0, NOW));

        assertTrue(decision.allowed());
        assertNull(decision.rule());
        assertNull(decision.reason());
    }

    @Test
    void aBasicCustomerOverTheDailyLimitIsRejectedWithTheLimitInTheReason() {
        UserView customer = customer();

        Decision decision = fraud.check(command(customer, "302.50", "4800.00", 0, NOW));

        assertFalse(decision.allowed());
        assertEquals("DAILY_LIMIT_EXCEEDED", decision.rule());
        assertTrue(decision.reason().toLowerCase().contains("daily limit"),
                decision.reason());
        assertTrue(decision.reason().contains("5000.00"), decision.reason());
        assertTrue(decision.reason().contains("5102.50"), decision.reason());
    }

    @Test
    void aBasicCustomerMaySpendExactlyTheDailyLimit() {
        UserView customer = customer();

        Decision decision = fraud.check(command(customer, "1000.00", "4000.00", 0, NOW));

        assertTrue(decision.allowed());
    }

    @Test
    void aVerifiedCustomerGetsTheHigherDailyLimit() {
        UserView customer = customer();
        accounts.approveVerification(customer.id(), WalletService.SYSTEM_ACTOR_ID);

        Decision exceeded = fraud.check(command(customer, "1002.50", "29000.00", 0, NOW));
        Decision exact = fraud.check(command(customer, "1000.00", "29000.00", 0, NOW));

        assertFalse(exceeded.allowed());
        assertEquals("DAILY_LIMIT_EXCEEDED", exceeded.rule());
        assertTrue(exceeded.reason().contains("30000.00"), exceeded.reason());
        assertTrue(exact.allowed());
    }

    @Test
    void fourAttemptsInSixtySecondsAreStillAllowed() {
        UserView customer = customer();

        Decision decision = fraud.check(command(customer, "50.00", "0.00", 4, NOW));

        assertTrue(decision.allowed());
    }

    @Test
    void fiveAttemptsInSixtySecondsBlockTheAccountForTenMinutes() {
        UserView customer = customer();

        Decision blocked = fraud.check(command(customer, "50.00", "0.00", 5, NOW));

        assertFalse(blocked.allowed());
        assertEquals("VELOCITY", blocked.rule());
        assertEquals(NOW.plus(Duration.ofMinutes(10)), blocked.blockedUntil());

        Decision stillBlocked = fraud.check(command(customer, "50.00", "0.00", 0,
                NOW.plusSeconds(1)));
        assertFalse(stillBlocked.allowed());
        assertEquals("ACCOUNT_BLOCKED", stillBlocked.rule());

        Decision afterTenMinutes = fraud.check(command(customer, "50.00", "0.00", 0,
                NOW.plus(Duration.ofMinutes(10)).plusSeconds(1)));
        assertTrue(afterTenMinutes.allowed());
    }

    private UserView customer() {
        return accounts.register(new RegisterRequest("Fraud Customer",
                "fraud-" + UUID.randomUUID() + "@example.com",
                "+2010" + String.format("%08d",
                        Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L)),
                "password123"));
    }

    private static Command command(UserView customer, String amount, String spentToday,
            int recentCount, Instant at) {
        return new Command(customer.id(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "123456", money(amount), money(spentToday), recentCount, at);
    }

    private static Money money(String value) {
        return new Money(new BigDecimal(value));
    }
}
