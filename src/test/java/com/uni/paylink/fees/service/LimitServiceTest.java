package com.uni.paylink.fees.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.fees.dto.LimitRuleChangeView;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.service.WalletService;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/** US-05 and US-21: the daily limit is configuration, and changing it is recorded. */
@Transactional
class LimitServiceTest extends DatabaseTest {

    @Autowired
    private LimitService limits;

    @Autowired
    private AccountService accounts;

    @Test
    void theSeededLimitsAreTheBriefsLimits() {
        assertEquals(egp("5000.00"), limits.dailyLimit("BASIC"));
        assertEquals(egp("30000.00"), limits.dailyLimit("verified"),
                "the level is case-insensitive, like the service code");
    }

    @Test
    void anAdminChangeAppliesToTheNextReadAndKeepsTheOldValue() {
        UUID adminId = adminAccount();

        limits.update("BASIC", new BigDecimal("6000.00"), adminId);

        assertEquals(egp("6000.00"), limits.dailyLimit("BASIC"));
        LimitRuleChangeView change = limits.changes("BASIC").get(0);
        assertEquals(egp("5000.00"), change.oldDailyLimit());
        assertEquals(egp("6000.00"), change.newDailyLimit());
        assertEquals(adminId, change.changedBy());
    }

    @Test
    void aZeroOrNegativeLimitIsRejectedAndNothingIsWritten() {
        UUID adminId = adminAccount();

        assertThrows(InvalidLimitException.class,
                () -> limits.update("BASIC", BigDecimal.ZERO, adminId));
        assertThrows(InvalidLimitException.class,
                () -> limits.update("BASIC", new BigDecimal("-1.00"), adminId));

        assertEquals(egp("5000.00"), limits.dailyLimit("BASIC"));
        assertTrue(limits.changes("BASIC").isEmpty());
    }

    @Test
    void anUnknownLevelIsANotFound() {
        assertThrows(UnknownLimitException.class, () -> limits.dailyLimit("GOLD"));
    }

    private UUID adminAccount() {
        return accounts.createAccount(new RegisterRequest("Limit Admin",
                "limit-admin-" + UUID.randomUUID() + "@example.com", phone(), "password123"),
                UserType.ADMIN, WalletService.SYSTEM_ACTOR_ID).id();
    }

    private static String phone() {
        return "+2010" + String.format("%08d",
                Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L));
    }

    private static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }
}
