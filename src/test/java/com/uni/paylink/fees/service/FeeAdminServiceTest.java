package com.uni.paylink.fees.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.fees.dto.CreateFeeRuleRequest;
import com.uni.paylink.fees.dto.FeeQuote;
import com.uni.paylink.fees.dto.FeeRuleChangeView;
import com.uni.paylink.fees.dto.UpdateFeeRuleRequest;
import com.uni.paylink.fees.repository.FeeRuleChangeRepository;
import com.uni.paylink.fees.repository.FeeRuleRepository;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.service.WalletService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * US-21: an administrator changes a fee without a deployment, the next quote uses it, and the
 * change itself is saved with its author and its before/after values.
 */
@Transactional
class FeeAdminServiceTest extends DatabaseTest {

    private static final String SERVICE = "TELEVISION";

    @Autowired
    private FeeAdminService admin;

    @Autowired
    private FeeService fees;

    @Autowired
    private FeeRuleRepository rules;

    @Autowired
    private FeeRuleChangeRepository history;

    @Autowired
    private AccountService accounts;

    @Test
    void creatingAServiceMakesItQuoteableAndSavesTheChange() {
        UUID adminId = adminAccount();

        admin.create(new CreateFeeRuleRequest(SERVICE, "FIXED", decimal("1.00"),
                null, null, null, null, null), adminId);

        assertEquals(egp("1.00"), fees.quote("television", egp("100.00")).fee());
        List<FeeRuleChangeView> changes = admin.changes("television");
        assertEquals(1, changes.size());
        assertEquals("CREATED", changes.get(0).action());
        assertNull(changes.get(0).oldValues(), "a new rule has no previous values");
        assertEquals("1.00", changes.get(0).newValues().get("fixedAmount"));
        assertEquals(adminId, changes.get(0).changedBy());
    }

    @Test
    void updatingAFeeChangesTheNextQuoteAndKeepsBothValues() {
        UUID adminId = adminAccount();
        admin.create(new CreateFeeRuleRequest(SERVICE, "FIXED", decimal("1.00"),
                null, null, null, null, null), adminId);

        admin.update(SERVICE, new UpdateFeeRuleRequest("FIXED", decimal("3.00"),
                null, null, null, null, null), adminId);

        FeeQuote quote = fees.quote(SERVICE, egp("100.00"));
        assertEquals(egp("3.00"), quote.fee());
        assertEquals(egp("1.20"), quote.agentCommission(), "40% of the new fee");

        FeeRuleChangeView updated = admin.changes(SERVICE).stream()
                .filter(change -> "UPDATED".equals(change.action()))
                .findFirst()
                .orElseThrow();
        assertEquals("1.00", updated.oldValues().get("fixedAmount"));
        assertEquals("3.00", updated.newValues().get("fixedAmount"));
        assertEquals(2, admin.changes(SERVICE).size(), "the creation and the update are both kept");
    }

    @Test
    void changingTheStrategyClearsThePreviousParameters() {
        UUID adminId = adminAccount();
        admin.create(new CreateFeeRuleRequest(SERVICE, "FIXED", decimal("1.00"),
                null, null, null, null, null), adminId);

        admin.update(SERVICE, new UpdateFeeRuleRequest("PERCENTAGE", null, decimal("2.0"),
                decimal("1.50"), null, null, null), adminId);

        assertEquals(egp("2.00"), fees.quote(SERVICE, egp("100.00")).fee());
        assertNull(rules.findByServiceCode(SERVICE).orElseThrow().getFixedAmount(),
                "the old strategy's parameter must not survive the switch");
    }

    @Test
    void aMixedOrNegativeShapeIsRejectedAndNothingIsWritten() {
        UUID adminId = adminAccount();

        assertThrows(InvalidFeeRuleException.class, () -> admin.create(new CreateFeeRuleRequest(
                "RADIO", "FIXED", decimal("1.00"), decimal("1.5"), null, null, null, null), adminId));
        assertThrows(InvalidFeeRuleException.class, () -> admin.create(new CreateFeeRuleRequest(
                "RADIO", "PERCENTAGE", null, decimal("1.5"), decimal("-0.01"),
                null, null, null), adminId));
        assertThrows(InvalidFeeRuleException.class, () -> admin.create(new CreateFeeRuleRequest(
                "RADIO", "PRICED_BY_MOOD", null, null, null, null, null, null), adminId));

        assertTrue(rules.findByServiceCode("RADIO").isEmpty());
        assertTrue(history.findByServiceCodeOrderByChangedAtDesc("RADIO").isEmpty());
    }

    @Test
    void updatingAnUnknownServiceIsANotFound() {
        UUID adminId = adminAccount();

        assertThrows(UnknownServiceException.class, () -> admin.update("NOT_A_SERVICE",
                new UpdateFeeRuleRequest("FIXED", decimal("1.00"), null, null, null, null, null),
                adminId));
    }

    private UUID adminAccount() {
        return accounts.createAccount(new RegisterRequest("Fee Admin",
                "fee-admin-" + UUID.randomUUID() + "@example.com", phone(), "password123"),
                UserType.ADMIN, WalletService.SYSTEM_ACTOR_ID).id();
    }

    private static String phone() {
        return "+2010" + String.format("%08d",
                Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L));
    }

    private static BigDecimal decimal(String value) {
        return new BigDecimal(value);
    }

    private static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }
}
